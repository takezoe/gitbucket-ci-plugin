package io.github.gitbucket.ci.service

import gitbucket.core.model.Account
import io.github.gitbucket.ci.manager.BuildManager
import io.github.gitbucket.ci.model._
import io.github.gitbucket.ci.model.Profile._
import gitbucket.core.model.Profile.profile.blockingApi._
import gitbucket.core.service.{AccountService, RepositoryService}
import io.github.gitbucket.ci.util.CIUtils
import org.apache.commons.io.FileUtils
import org.slf4j.LoggerFactory
import scala.jdk.CollectionConverters._

case class BuildJob(
  userName: String,
  repositoryName: String,
  buildUserName: String,
  buildRepositoryName: String,
  buildNumber: Int,
  buildBranch: String,
  sha: String,
  commitMessage: String,
  commitUserName: String,
  commitMailAddress: String,
  commitBeforeSha: Option[String],
  pullRequestId: Option[Int],
  pullRequestTitle: Option[String],
  pullRequestTargetBranch: Option[String],
  queuedTime: java.util.Date,
  startTime: Option[java.util.Date],
  buildAuthor: Account,
  config: CIConfig,
  releaseTag: Option[String] = None,
  releaseName: Option[String] = None
)

object BuildNumberGenerator extends CIService with AccountService with RepositoryService {

  private val map = new scala.collection.mutable.HashMap[(String, String), Int]()

  def generateBuildNumber(userName: String, repositoryName: String)(implicit s: Session): Int = synchronized {
    val buildNumber = map.get((userName, repositoryName)).map(_ + 1).getOrElse {
      (getCIResults(userName, repositoryName).map(_.buildNumber) match {
        case Nil => 0
        case seq => seq.max
      }) + 1
    }

    map.put((userName, repositoryName), buildNumber)

    buildNumber
  }

}

trait CIService { self: AccountService with RepositoryService =>

  private val logger = LoggerFactory.getLogger(classOf[CIService])

  def saveCISystemConfig(config: CISystemConfig)(implicit s: Session): Unit = {
    CISystemConfigs.map { t =>
      (t.maxBuildHistory, t.maxParallelBuilds, t.enableDocker, t.dockerCommand.?, t.enableDockerCompose, t.dockerComposeCommand.?, t.buildTimeoutMinutes, t.maxKeptWorkspaces)
    }.update((config.maxBuildHistory, config.maxParallelBuilds, config.enableDocker, config.dockerCommand, config.enableDockerCompose, config.dockerComposeCommand, config.buildTimeoutMinutes, config.maxKeptWorkspaces))
  }

  def loadCISystemConfig()(implicit s: Session): CISystemConfig = {
    CISystemConfigs.first
  }

  def saveCIConfig(userName: String, repositoryName: String, config: Option[CIConfig])(implicit s: Session): Unit = {
    CIConfigs.filter { t =>
      (t.userName === userName.bind) && (t.repositoryName === repositoryName.bind)
    }.delete

    config.foreach { config => CIConfigs += config }
  }

  def loadCIConfig(userName: String, repositoryName: String)(implicit s: Session): Option[CIConfig] = {
    CIConfigs.filter { t =>
      (t.userName === userName.bind) && (t.repositoryName === repositoryName.bind)
    }.firstOption
  }

  def getCIResults(userName: String, repositoryName: String)(implicit s: Session): Seq[CIResult] = {
    CIResults.filter { t =>
      (t.userName === userName.bind) && (t.repositoryName === repositoryName.bind)
    }.list
  }

  def getCIResult(userName: String, repositoryName: String, buildNumber: Int)(implicit s: Session): Option[CIResult] = {
    CIResults.filter { t =>
      (t.userName === userName.bind) && (t.repositoryName === repositoryName.bind) && (t.buildNumber === buildNumber.bind)
    }.firstOption
  }

  def getLatestCIStatus(userName: String, repositoryName: String, branchName: String)(implicit s: Session): String = {
    if (BuildManager.queue.iterator.asScala.exists{ job =>
      job.userName == userName && job.repositoryName == repositoryName && job.buildBranch == branchName
    }){
      "waiting"
    } else if ( BuildManager.threads.asScala.exists{ thread =>
      thread.runningJob.get.exists { job =>
        job.userName == userName && job.repositoryName == repositoryName && job.buildBranch == branchName
      }
    }){
      "running"
    } else {
      CIResults.filter { t =>
        (t.userName === userName.bind) && (t.repositoryName === repositoryName.bind) && (t.buildBranch === branchName.bind)
      }.sortBy(_.buildNumber.desc).map{_.status}.firstOption.getOrElse("uknown")
    }
  }

  def runBuild(userName: String, repositoryName: String, buildUserName: String, buildRepositoryName: String,
               buildBranch: String, sha: String, commitMessage: String, commitUserName: String, commitMailAddress: String,
               pullRequestId: Option[Int], buildAuthor: Account, config: CIConfig,
               commitBeforeSha: Option[String] = None, pullRequestTitle: Option[String] = None,
               pullRequestTargetBranch: Option[String] = None,
               releaseTag: Option[String] = None, releaseName: Option[String] = None)(implicit s: Session): Unit = {
    BuildManager.queueBuildJob(BuildJob(
      userName                = userName,
      repositoryName          = repositoryName,
      buildUserName           = buildUserName,
      buildRepositoryName     = buildRepositoryName,
      buildNumber             = BuildNumberGenerator.generateBuildNumber(userName, repositoryName),
      buildBranch             = buildBranch,
      sha                     = sha,
      commitMessage           = commitMessage,
      commitUserName          = commitUserName,
      commitMailAddress       = commitMailAddress,
      commitBeforeSha         = commitBeforeSha,
      pullRequestId           = pullRequestId,
      pullRequestTitle        = pullRequestTitle,
      pullRequestTargetBranch = pullRequestTargetBranch,
      queuedTime              = new java.util.Date(),
      startTime               = None,
      buildAuthor             = buildAuthor,
      config                  = config,
      releaseTag              = releaseTag,
      releaseName             = releaseName
    ))
  }

  def cancelBuild(userName: String, repositoryName: String, buildNumber: Int): Unit = {
    BuildManager.threads.asScala.find { thread =>
      thread.runningJob.get.exists { job =>
        job.userName == userName && job.repositoryName == repositoryName && job.buildNumber == buildNumber
      }
    }.foreach { thread =>
      thread.cancel()
    }
  }

  def getRunningJobs(userName: String, repositoryName: String): Seq[(BuildJob, StringBuffer)] = {
    BuildManager.threads.asScala
      .map { thread => (thread, thread.runningJob.get) }
      .collect { case (thread, Some(job)) if(job.userName == userName && job.repositoryName == repositoryName) =>
        (job, thread.sb)
      }
      .toSeq
  }

  def getQueuedJobs(userName: String, repositoryName: String): Seq[BuildJob] = {
    BuildManager.queue.iterator.asScala.filter { job =>
      job.userName == userName && job.repositoryName == repositoryName
    }.toSeq
  }

  def saveCIResult(result: CIResult, output: String, systemConfig: CISystemConfig)(implicit s: Session): Unit = {
    // Delete older results
    val results = getCIResults(result.userName, result.repositoryName).sortBy(_.buildNumber)
    if (results.length >= systemConfig.maxBuildHistory){
      results.take(results.length - systemConfig.maxBuildHistory + 1).foreach { result =>
        // Audit log the deletion before it happens
        logger.info(
          s"Deleting CI build history for ${result.userName}/${result.repositoryName}#${result.buildNumber} " +
          s"(exceeded maxBuildHistory=${systemConfig.maxBuildHistory})"
        )

        // Delete from database
        CIResults.filter { t =>
          (t.userName       === result.userName.bind) &&
          (t.repositoryName === result.repositoryName.bind) &&
          (t.buildNumber    === result.buildNumber.bind)
        }.delete

        // Delete files
        val buildDir = CIUtils.getBuildDir(result.userName, result.repositoryName, result.buildNumber)
        if(buildDir.exists){
          FileUtils.deleteQuietly(buildDir)
        }
      }
    }

    // Insert new result
    CIResults += result

    // Save result output as file
    val buildDir = CIUtils.getBuildDir(result.userName, result.repositoryName, result.buildNumber)
    if(!buildDir.exists){
      buildDir.mkdirs()
    }
    FileUtils.write(new java.io.File(buildDir, CIUtils.OutputFileName), output, "UTF-8")

    // Older builds keep only their log: workspaces and tool caches are what fills the disk.
    val stored = getCIResults(result.userName, result.repositoryName).map(_.buildNumber)
    CIUtils.buildsToTrim(stored, systemConfig.maxKeptWorkspaces).foreach { buildNumber =>
      val trimmed = CIUtils.trimBuildDir(CIUtils.getBuildDir(result.userName, result.repositoryName, buildNumber))
      val failed = trimmed.collect { case (file, false) => file.getName }
      if (failed.nonEmpty) {
        logger.warn(
          s"Could not delete ${failed.mkString(", ")} from the build directory of " +
          s"${result.userName}/${result.repositoryName}#${buildNumber}; will retry after the next build"
        )
      } else if (trimmed.nonEmpty) {
        logger.info(
          s"Trimmed build directory of ${result.userName}/${result.repositoryName}#${buildNumber} to its log " +
          s"(exceeded maxKeptWorkspaces=${systemConfig.maxKeptWorkspaces})"
        )
      }
    }
  }

  def getCIResultOutput(result: CIResult): String = {
    val buildDir = CIUtils.getBuildDir(result.userName, result.repositoryName, result.buildNumber)
    val file = new java.io.File(buildDir, CIUtils.OutputFileName)
    if(file.exists){
      FileUtils.readFileToString(file, "UTF-8")
    } else ""
  }

//  @deprecated("Use RepositoryService#hasOwnerRole instead.", "1.0.0")
//  def hasOwnerRole(owner: String, repository: String, loginAccount: Option[Account])(implicit s: Session): Boolean = {
//    loginAccount match {
//      case Some(a) if(a.isAdmin) => true
//      case Some(a) if(a.userName == owner) => true
//      case Some(a) if(getGroupMembers(owner).exists(_.userName == a.userName)) => true
//      case Some(a) if(getCollaboratorUserNames(owner, repository, Seq(Role.ADMIN)).contains(a.userName)) => true
//      case _ => false
//    }
//  }

}
