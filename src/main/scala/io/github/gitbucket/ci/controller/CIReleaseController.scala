package io.github.gitbucket.ci.controller

import gitbucket.core.api.{ApiRelease, CreateARelease, JsonFormat}
import gitbucket.core.controller.{Context, ReleaseController}
import gitbucket.core.model.Account
import gitbucket.core.model.Profile.profile.blockingApi._
import gitbucket.core.util.Implicits.context2ApiJsonFormatContext
import gitbucket.core.util.RepositoryName
import io.github.gitbucket.ci.service.{CIReleaseTrigger, CIService}
import org.scalatra.BadRequest

/**
 * Replaces GitBucket's ReleaseController so creating a release queues a build of the tagged commit
 * when the repository has "Build on release" enabled. Both the inherited web form route and the
 * GitHub-compatible API create route below go through the overridden createRelease.
 *
 * GitBucket 4.48 has no release hook in the plugin API, which is why this wraps the release
 * controller instead.
 */
class CIReleaseController extends ReleaseController with CIService {

  override def createRelease(owner: String, repository: String, name: String, content: Option[String],
                             tag: String, loginAccount: Account)
                            (implicit context: Context, s: Session): Int = {
    val result = super.createRelease(owner, repository, name, content, tag, loginAccount)
    CIReleaseTrigger.trigger(owner, repository, tag, name, loginAccount.userName)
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
}
