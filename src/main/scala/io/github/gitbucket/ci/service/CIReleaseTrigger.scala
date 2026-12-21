package io.github.gitbucket.ci.service

import gitbucket.core.model.Profile.profile.blockingApi._
import gitbucket.core.service.{AccountService, RepositoryService}
import gitbucket.core.servlet.Database
import gitbucket.core.util.Directory.getRepositoryDir
import gitbucket.core.util.JGitUtil
import org.eclipse.jgit.api.Git
import org.slf4j.LoggerFactory

import scala.util.Using
import scala.util.control.NonFatal

/**
 * Optional ServletContext listener so another plugin that handles release creation (for example
 * one that wraps ReleaseController) can notify CI about a created release.
 */
class CIReleaseListener {
  def releaseCreated(owner: String, repository: String, tag: String, name: String, actor: String): Unit = {
    CIReleaseTrigger.trigger(owner, repository, tag, name, actor)
  }
}

object CIReleaseTrigger {
  val AttributeName = "gitbucket-ci-release-listener"
  private val logger = LoggerFactory.getLogger(CIReleaseTrigger.getClass)

  private object Store extends CIService with AccountService with RepositoryService

  /**
   * Queues a build of the release's tag when the repository has "Build on release" enabled.
   * Never lets a CI failure break release creation.
   */
  def trigger(owner: String, repository: String, tag: String, releaseName: String, actor: String): Unit = {
    try {
      Database() withTransaction { implicit session =>
        Store.loadCIConfig(owner, repository).filter(_.buildOnRelease).foreach { config =>
          Store.getAccountByUserName(actor).foreach { account =>
            Using.resource(Git.open(getRepositoryDir(owner, repository))) { git =>
              Option(git.getRepository.resolve(s"refs/tags/$tag")) match {
                case Some(objectId) =>
                  val revCommit = JGitUtil.getRevCommitFromId(git, objectId)
                  Store.runBuild(
                    userName            = owner,
                    repositoryName      = repository,
                    buildUserName       = owner,
                    buildRepositoryName = repository,
                    buildBranch         = tag,
                    sha                 = revCommit.getName,
                    commitMessage       = revCommit.getShortMessage,
                    commitUserName      = revCommit.getCommitterIdent.getName,
                    commitMailAddress   = revCommit.getCommitterIdent.getEmailAddress,
                    pullRequestId       = None,
                    buildAuthor         = account,
                    config              = config,
                    commitBeforeSha     = revCommit.getParents.headOption.map(_.name),
                    releaseTag          = Some(tag),
                    releaseName         = Some(releaseName)
                  )
                  logger.info(s"CI: release $tag in $owner/$repository queued a build of ${revCommit.getName}")
                case None =>
                  logger.warn(s"CI: release $tag in $owner/$repository skipped — tag refs/tags/$tag not found")
              }
            }
          }
        }
      }
    } catch {
      case NonFatal(e) =>
        logger.warn(s"CI: could not queue a build for release $tag in $owner/$repository", e)
    }
  }
}
