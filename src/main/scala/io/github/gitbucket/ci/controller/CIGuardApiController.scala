package io.github.gitbucket.ci.controller

import gitbucket.core.controller.ApiController
import gitbucket.core.model.Profile.profile.blockingApi._

/**
 * Serves the GitHub-compatible API routes so branch protection on PR merges can reject the request
 * before the core handler merges. GitBucket 4.48's API merge route is referrersOnly and does not
 * check write access or required status checks itself.
 */
class CIGuardApiController extends ApiController with CIBranchProtectionGuard {

  before("/api/v3/repos/:owner/:repository/pulls/:id/merge") {
    if(request.getMethod.equalsIgnoreCase("PUT")){
      import gitbucket.core.util.Implicits.request2Session
      val parts = pathParts
      if(parts.length >= 8){
        // /api/v3/repos/:owner/:repository/pulls/:id/merge
        val owner = parts(3)
        val repository = parts(4)
        parts(6).toIntOption.foreach { issueId =>
          context.loginAccount.foreach { account =>
            if(!hasDeveloperRole(owner, repository, Some(account))){
              rejectRequest("You do not have permission to merge pull requests in this repository.")
            }
          }
          guardProtectedBranchMerge(owner, repository, issueId)
        }
      }
    }
  }

}
