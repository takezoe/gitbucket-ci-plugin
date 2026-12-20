package io.github.gitbucket.ci.controller

import gitbucket.core.controller.ReleaseController
import gitbucket.core.model.Profile.profile.blockingApi._
import io.github.gitbucket.ci.service.CIService

/**
 * Serves ReleaseController's routes so the per-repository admin-only release guard can reject
 * create/edit/delete requests before the action changes anything. Viewing releases and
 * downloading assets stay open; API release routes are guarded in CIGuardApiController.
 */
class CIReleaseController extends ReleaseController with CIService with CIAdminGuard {

  before("/:owner/:repository/releases/*/create") { guardReleaseAdmin() }
  before("/:owner/:repository/releases/*/edit")   { guardReleaseAdmin() }
  before("/:owner/:repository/releases/*/delete") { guardReleaseAdmin() }

  private def guardReleaseAdmin(): Unit = {
    import gitbucket.core.util.Implicits.request2Session
    val parts = pathParts
    if(parts.length >= 5){
      // /:owner/:repository/releases/<tag>/<create|edit|delete>
      val tag = parts.slice(3, parts.length - 1).mkString("/")
      guardAdminOnly(parts(0), parts(1), _.restrictReleasesToAdmins,
        "Only administrators can manage releases.",
        s"CI: release $tag in ${parts(0)}/${parts(1)} rejected for $currentUserName — release management is restricted to administrators")
    }
  }
}
