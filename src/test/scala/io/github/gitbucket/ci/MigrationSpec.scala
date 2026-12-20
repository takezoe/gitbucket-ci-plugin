package io.github.gitbucket.ci

import java.sql.DriverManager

import com.dimafeng.testcontainers.{MySQLContainer, PostgreSQLContainer}
import io.github.gitbucket.solidbase.Solidbase
import io.github.gitbucket.solidbase.model.Module
import liquibase.database.core.{H2Database, MySQLDatabase, PostgresDatabase}
import org.junit.runner.Description
import org.scalatest.Tag
import org.scalatest.funsuite.AnyFunSuite
import scala.jdk.CollectionConverters._
import scala.util.Using
import org.testcontainers.utility.DockerImageName

object ExternalDBTest extends Tag("ExternalDBTest")

class MigrationSpec extends AnyFunSuite {

  val plugin = Class.forName("Plugin").newInstance().asInstanceOf[gitbucket.core.plugin.Plugin]

  test("Migration H2") {
    new Solidbase().migrate(
      DriverManager.getConnection("jdbc:h2:mem:test", "sa", "sa"),
      Thread.currentThread().getContextClassLoader(),
      new H2Database(),
      new Module(plugin.pluginId, plugin.versions.asJava)
    )
  }

  test("Migration H2 keeps every stored workspace by default") {
    val conn = DriverManager.getConnection("jdbc:h2:mem:kept-workspaces", "sa", "sa")
    try {
      new Solidbase().migrate(conn, Thread.currentThread().getContextClassLoader(), new H2Database(),
        new Module(plugin.pluginId, plugin.versions.asJava))
      Using.resource(conn.createStatement().executeQuery("SELECT MAX_BUILD_HISTORY, MAX_KEPT_WORKSPACES FROM CI_SYSTEM_CONFIG")) { rs =>
        assert(rs.next())
        assert(rs.getInt("MAX_KEPT_WORKSPACES") == rs.getInt("MAX_BUILD_HISTORY"))
      }
    } finally {
      conn.close()
    }
  }

  test("Migration H2 adds admin-only restrictions with safe defaults") {
    val conn = DriverManager.getConnection("jdbc:h2:mem:admin-only-migration", "sa", "sa")
    try {
      val classLoader = Thread.currentThread().getContextClassLoader()
      new Solidbase().migrate(conn, classLoader, new H2Database(),
        new Module(plugin.pluginId, plugin.versions.dropRight(1).asJava))
      conn.createStatement().executeUpdate(
        "INSERT INTO CI_CONFIG (USER_NAME, REPOSITORY_NAME, BUILD_TYPE, BUILD_SCRIPT, NOTIFICATION, SKIP_WORDS, RUN_WORDS, BUILD_FORK_PULL_REQUESTS) " +
        "VALUES ('root', 'test', 'script', 'echo', false, '', '', false)")
      new Solidbase().migrate(conn, classLoader, new H2Database(),
        new Module(plugin.pluginId, plugin.versions.asJava))
      Using.resource(conn.createStatement().executeQuery(
        "SELECT RESTRICT_RELEASES_TO_ADMINS, RESTRICT_PR_CLOSE_TO_ADMINS, RESTRICT_BUILD_TRIGGERS_TO_ADMINS " +
        "FROM CI_CONFIG WHERE USER_NAME = 'root'")) { rs =>
        assert(rs.next())
        assert(!rs.getBoolean("RESTRICT_RELEASES_TO_ADMINS"))
        assert(!rs.getBoolean("RESTRICT_PR_CLOSE_TO_ADMINS"))
        assert(!rs.getBoolean("RESTRICT_BUILD_TRIGGERS_TO_ADMINS"))
      }
    } finally {
      conn.close()
    }
  }

  implicit private val suiteDescription: Description = Description.createSuiteDescription(getClass)

  Seq("8.0", "5.7").foreach { tag =>
    test(s"Migration MySQL $tag", ExternalDBTest) {
      val container = new MySQLContainer() {
        override val container = new org.testcontainers.containers.MySQLContainer(s"mysql:$tag") {
          override def getDriverClassName = "org.mariadb.jdbc.Driver"
        }
        // TODO https://github.com/testcontainers/testcontainers-java/issues/736
        container.withCommand("mysqld --default-authentication-plugin=mysql_native_password")
      }
      container.start()
      try {
        new Solidbase().migrate(
          DriverManager.getConnection(s"${container.jdbcUrl}?useSSL=false", container.username, container.password),
          Thread.currentThread().getContextClassLoader(),
          new MySQLDatabase(),
          new Module(plugin.pluginId, plugin.versions.asJava)
        )
      } finally {
        container.stop()
      }
    }
  }

  Seq("11", "10").foreach { tag =>
    test(s"Migration PostgreSQL $tag", ExternalDBTest) {
      val container = PostgreSQLContainer(DockerImageName.parse(s"postgres:$tag"))

      container.start()
      try {
        new Solidbase().migrate(
          DriverManager.getConnection(container.jdbcUrl, container.username, container.password),
          Thread.currentThread().getContextClassLoader(),
          new PostgresDatabase(),
          new Module(plugin.pluginId, plugin.versions.asJava)
        )
      } finally {
        container.stop()
      }
    }
  }

}
