package io.github.gitbucket.ci.controller

import gitbucket.core.controller.PullRequestsController
import gitbucket.core.model.Profile.profile.blockingApi._
import io.github.gitbucket.ci.service.CIService

/**
 * Serves PullRequestsController's routes so the per-repository admin-only close/merge guard can
 * reject the web merge request before it runs.
 */
class CIPullRequestsController extends PullRequestsController with CIService with CIAdminGuard {

  before("/:owner/:repository/pull/:id/merge") {
    import gitbucket.core.util.Implicits.request2Session
    val parts = pathParts
    if(parts.length >= 5){
      // /:owner/:repository/pull/:id/merge
      val owner = parts(0)
      val repository = parts(1)
      val issueId = parts(3)
      guardAdminOnly(owner, repository, _.restrictPrCloseToAdmins,
        "Only administrators can close or merge pull requests.",
        s"CI: pull request #$issueId close/merge in $owner/$repository rejected for $currentUserName — pull request close/merge is restricted to administrators")
    }
  }
}
