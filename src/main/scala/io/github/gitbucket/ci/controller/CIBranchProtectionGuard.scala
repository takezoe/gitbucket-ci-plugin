package io.github.gitbucket.ci.controller

import gitbucket.core.controller.ControllerBase
import gitbucket.core.model.CommitState
import gitbucket.core.model.Profile.profile.blockingApi._
import gitbucket.core.service.{AccountService, CommitStatusService, ProtectedBranchService, PullRequestService, RepositoryService}
import org.slf4j.LoggerFactory

object CIBranchProtectionGuard {

  /**
   * Pure merge-permission decision used by the web and API merge guards: returns the reason the
   * merge is blocked, or None when branch protection allows it.
   */
  def mergeBlockReason(
    branch: String,
    pushAllowed: Boolean,
    statusCheckRequired: Boolean,
    requiredContexts: Seq[String],
    passedContexts: Set[String]
  ): Option[String] = {
    if(!pushAllowed){
      Some(s"You do not have permission to merge into $branch (branch protection).")
    }else if(statusCheckRequired){
      val missing = requiredContexts.filterNot(passedContexts.contains)
      if(missing.nonEmpty){
        Some(s"Required status checks must pass before merging into $branch: ${missing.mkString(", ")}")
      }else{
        None
      }
    }else{
      None
    }
  }

}

/**
 * Enforces GitBucket branch protection on pull request merges. GitBucket 4.48 only disables the
 * merge button in the web merge guide; the web merge route and the API merge route do not check
 * required status contexts or push restrictions, so the plugin checks both before the merge runs.
 */
trait CIBranchProtectionGuard { self: ControllerBase with AccountService with RepositoryService
  with PullRequestService with ProtectedBranchService with CommitStatusService =>

  private lazy val logger = LoggerFactory.getLogger(getClass)

  /** Path segments of the current request below the context path, without empty segments. */
  protected def pathParts: Seq[String] =
    request.getRequestURI.substring(request.getContextPath.length).split("/").filter(_.nonEmpty).toSeq

  private def jsonEscape(value: String): String =
    value.flatMap {
      case '"'  => "\\\""
      case '\\' => "\\\\"
      case c if c < ' ' => " "
      case c => c.toString
    }

  /** Halts the request with 403, as JSON for /api/ routes and as a plain page for web routes. */
  protected def rejectRequest(message: String): Nothing = {
    val path = request.getRequestURI.substring(request.getContextPath.length)
    if(path.startsWith("/api/")){
      response.setContentType("application/json; charset=utf-8")
      halt(403, s"""{"message":"${jsonEscape(message)}"}""")
    }else{
      response.setContentType("text/html; charset=utf-8")
      halt(403, s"<html><body><h1>403 Forbidden</h1><p>${message.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")}</p></body></html>")
    }
  }

  protected def guardProtectedBranchMerge(owner: String, repository: String, issueId: Int): Unit = {
    import gitbucket.core.util.Implicits.request2Session
    context.loginAccount.foreach { account =>
      getPullRequest(owner, repository, issueId).foreach { case (issue, pullreq) =>
        if(!issue.closed){
          val protection = getProtectedBranchInfo(owner, repository, pullreq.branch)
          if(protection.enabled){
            val statusCheckRequired = protection.needStatusCheck(account.userName)
            val passedContexts =
              if(statusCheckRequired){
                getCommitStatuses(owner, repository, pullreq.commitIdTo)
                  .filter(_.state == CommitState.SUCCESS)
                  .map(_.context)
                  .toSet
              }else{
                Set.empty[String]
              }
            CIBranchProtectionGuard.mergeBlockReason(
              branch = pullreq.branch,
              pushAllowed = protection.isPushAllowed(account.userName),
              statusCheckRequired = statusCheckRequired,
              requiredContexts = protection.contexts.getOrElse(Nil),
              passedContexts = passedContexts
            ).foreach { reason =>
              logger.info(
                s"CI: pull request #$issueId merge into $owner/$repository@${pullreq.branch} rejected for ${account.userName} — $reason")
              rejectRequest(reason)
            }
          }
        }
      }
    }
  }

}
