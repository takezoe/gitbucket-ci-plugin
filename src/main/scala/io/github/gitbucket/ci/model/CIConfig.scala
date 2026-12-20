package io.github.gitbucket.ci.model

import scala.language.postfixOps

trait CIConfigComponent { self: gitbucket.core.model.Profile =>
  import profile.api._
  import self._

  lazy val CIConfigs = TableQuery[CIConfigs]

  class CIConfigs(tag: Tag) extends Table[CIConfig](tag, "CI_CONFIG") {
    val userName = column[String]("USER_NAME", O PrimaryKey)
    val repositoryName = column[String]("REPOSITORY_NAME")
    val buildType = column[String]("BUILD_TYPE")
    val buildScript = column[String]("BUILD_SCRIPT")
    val notification = column[Boolean]("NOTIFICATION")
    val skipWords = column[String]("SKIP_WORDS")
    val runWords = column[String]("RUN_WORDS")
    val buildForkPullRequests = column[Boolean]("BUILD_FORK_PULL_REQUESTS")
    val restrictReleasesToAdmins = column[Boolean]("RESTRICT_RELEASES_TO_ADMINS")
    val restrictPrCloseToAdmins = column[Boolean]("RESTRICT_PR_CLOSE_TO_ADMINS")
    val restrictBuildTriggersToAdmins = column[Boolean]("RESTRICT_BUILD_TRIGGERS_TO_ADMINS")
    def * = (userName, repositoryName, buildType, buildScript, notification, skipWords.?, runWords.?, buildForkPullRequests, restrictReleasesToAdmins, restrictPrCloseToAdmins, restrictBuildTriggersToAdmins) <> (CIConfig.tupled, CIConfig.unapply)
  }
}

case class CIConfig(
  userName: String,
  repositoryName: String,
  buildType: String,
  buildScript: String,
  notification: Boolean,
  skipWords: Option[String],
  runWords: Option[String],
  buildForkPullRequests: Boolean,
  restrictReleasesToAdmins: Boolean = false,
  restrictPrCloseToAdmins: Boolean = false,
  restrictBuildTriggersToAdmins: Boolean = false
){
  lazy val skipWordsSeq: Seq[String] = skipWords.map(_.split(",").map(_.trim).toSeq).getOrElse(Nil)
  lazy val runWordsSeq: Seq[String] = runWords.map(_.split(",").map(_.trim).toSeq).getOrElse(Nil)

  /**
   * Same-repo branches always build; code from a fork only builds
   * automatically if the repo owner has explicitly opted in.
   */
  def allowsBuild(isFork: Boolean): Boolean = !isFork || buildForkPullRequests
}
