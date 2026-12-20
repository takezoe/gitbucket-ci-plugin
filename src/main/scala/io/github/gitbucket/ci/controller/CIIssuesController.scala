package io.github.gitbucket.ci.controller

import gitbucket.core.controller.IssuesController
import gitbucket.core.model.Profile.profile.blockingApi._
import io.github.gitbucket.ci.service.CIService

/**
 * Serves IssuesController's routes so pull request close requests through the comment/state
 * endpoints and the batch state edit can be rejected before any issue is updated.
 */
class CIIssuesController extends IssuesController with CIService with CIAdminGuard {

  before("/:owner/:repository/issue_comments/new")   { guardIssueCommentClose() }
  before("/:owner/:repository/issue_comments/state") { guardIssueCommentClose() }
  before("/:owner/:repository/issues/batchedit/state") { guardBatchStateClose() }

  private def guardIssueCommentClose(): Unit = {
    if(params.get("action").contains("close")){
      import gitbucket.core.util.Implicits.request2Session
      val parts = pathParts
      if(parts.length >= 4){
        val owner = parts(0)
        val repository = parts(1)
        params.get("issueId").flatMap(_.trim.toIntOption).foreach { issueId =>
          getIssue(owner, repository, issueId.toString).foreach { issue =>
            if(issue.isPullRequest && !issue.closed){
              guardPullRequestClose(owner, repository, issueId)
            }
          }
        }
      }
    }
  }

  private def guardBatchStateClose(): Unit = {
    if(params.get("value").contains("close")){
      import gitbucket.core.util.Implicits.request2Session
      val parts = pathParts
      if(parts.length >= 4){
        val owner = parts(0)
        val repository = parts(1)
        val checked = params.getOrElse("checked", "")
        val issueIds = checked.split(",").iterator.map(_.trim).filter(_.nonEmpty).flatMap(_.toIntOption).toSeq
        issueIds
          .find { issueId =>
            getIssue(owner, repository, issueId.toString).exists(issue => issue.isPullRequest && !issue.closed)
          }
          .foreach { issueId =>
            guardPullRequestClose(owner, repository, issueId)
          }
      }
    }
  }

  private def guardPullRequestClose(owner: String, repository: String, issueId: Int)(implicit s: Session): Unit = {
    guardAdminOnly(owner, repository, _.restrictPrCloseToAdmins,
      "Only administrators can close or merge pull requests.",
      s"CI: pull request #$issueId close/merge in $owner/$repository rejected for $currentUserName — pull request close/merge is restricted to administrators")
  }
}
