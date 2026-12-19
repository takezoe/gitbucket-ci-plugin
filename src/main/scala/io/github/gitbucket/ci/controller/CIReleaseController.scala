package io.github.gitbucket.ci.controller

import gitbucket.core.api.{ApiRelease, CreateARelease, JsonFormat}
import gitbucket.core.controller.{Context, ReleaseController}
import gitbucket.core.model.Account
import gitbucket.core.model.Profile.profile.blockingApi._
import gitbucket.core.util.Directory.getRepositoryDir
import gitbucket.core.util.Implicits.context2ApiJsonFormatContext
import gitbucket.core.util.{JGitUtil, RepositoryName}
import io.github.gitbucket.ci.service.CIService
import org.eclipse.jgit.api.Git
import org.scalatra.BadRequest
import org.slf4j.LoggerFactory

import scala.util.Using
import scala.util.control.NonFatal

/**
 * Replaces GitBucket's ReleaseController so creating a release queues a build of the tagged commit
 * when the repository has "Build on release" enabled. Both the inherited web form route and the
 * GitHub-compatible API create route below go through the overridden createRelease.
 *
 * GitBucket 4.48 has no release hook in the plugin API, which is why this wraps the release
 * controller instead.
 */
class CIReleaseController extends ReleaseController with CIService {

  private val logger = LoggerFactory.getLogger(classOf[CIReleaseController])

  override def createRelease(owner: String, repository: String, name: String, content: Option[String],
                             tag: String, loginAccount: Account)
                            (implicit context: Context, s: Session): Int = {
    val result = super.createRelease(owner, repository, name, content, tag, loginAccount)
    triggerReleaseBuild(owner, repository, tag, name, loginAccount)
    result
  }

  // Same as ApiReleaseControllerBase's create route; the core API creates releases without
  // going through ReleaseController, so it is repeated here to reach the createRelease override.
  post("/api/v3/repos/:owner/:repository/releases")(writableUsersOnly { repository =>
    import gitbucket.core.util.Implicits.request2Session
    extractFromJsonBody[CreateARelease].map { data =>
      createRelease(
        repository.owner,
        repository.name,
        data.name.getOrElse(data.tag_name),
        data.body,
        data.tag_name,
        context.loginAccount.get
      )
      val release = getRelease(repository.owner, repository.name, data.tag_name).get
      val assets = getReleaseAssets(repository.owner, repository.name, data.tag_name)
      JsonFormat(ApiRelease(release, assets, context.loginAccount.get, RepositoryName(repository)))
    } getOrElse BadRequest()
  })

  /**
   * Queues a build of the release's tag when the repository has build-on-release enabled.
   * Never lets a CI failure break release creation.
   */
  private def triggerReleaseBuild(owner: String, repository: String, tag: String, releaseName: String,
                                  loginAccount: Account)(implicit s: Session): Unit = {
    try {
      loadCIConfig(owner, repository).filter(_.buildOnRelease) match {
        case None => ()
        case Some(config) =>
          Using.resource(Git.open(getRepositoryDir(owner, repository))) { git =>
            Option(git.getRepository.resolve(s"refs/tags/$tag")).map { objectId =>
              val revCommit = JGitUtil.getRevCommitFromId(git, objectId)
              runBuild(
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
                buildAuthor         = loginAccount,
                config              = config,
                commitBeforeSha     = revCommit.getParents.headOption.map(_.name),
                releaseTag          = Some(tag),
                releaseName         = Some(releaseName)
              )
              logger.info(s"CI: release $tag in $owner/$repository queued a build of ${revCommit.getName}")
            }.getOrElse {
              logger.warn(s"CI: release $tag in $owner/$repository skipped — tag refs/tags/$tag not found")
            }
          }
      }
    } catch {
      case NonFatal(e) =>
        logger.warn(s"CI: could not queue a build for release $tag in $owner/$repository", e)
    }
  }
}
