package io.github.gitbucket.ci.controller

import gitbucket.core.controller.PullRequestsController

/**
 * Serves PullRequestsController's routes so branch protection (required status checks and push
 * restrictions) is enforced before the web merge route runs. GitBucket's merge guide only disables
 * the merge button; the merge route itself does not check branch protection.
 */
class CIPullRequestsController extends PullRequestsController with CIBranchProtectionGuard {

  before("/:owner/:repository/pull/:id/merge") {
    if(request.getMethod.equalsIgnoreCase("POST")){
      val parts = pathParts
      if(parts.length >= 5){
        // /:owner/:repository/pull/:id/merge
        parts(3).toIntOption.foreach { issueId =>
          guardProtectedBranchMerge(parts(0), parts(1), issueId)
        }
      }
    }
  }

}
