package io.github.gitbucket.ci.controller

import gitbucket.core.api.JsonFormat
import gitbucket.core.controller.ApiController
import gitbucket.core.model.Account
import gitbucket.core.model.Profile.profile.blockingApi._
import gitbucket.core.service.RepositoryService.RepositoryInfo
import gitbucket.core.service.SystemSettingsService.SystemSettings
import io.github.gitbucket.ci.service.CIService

/**
 * Serves the GitHub-compatible API routes so the per-repository admin-only switches can reject
 * matching API requests before the core handler makes any change.
 */
class CIGuardApiController extends ApiController with CIService with CIAdminGuard {

  before("/api/v3/repos/:owner/:repository/releases") {
    if(request.getMethod.equalsIgnoreCase("POST")){
      import gitbucket.core.util.Implicits.request2Session
      guardApiRelease("POST")
    }
  }

  before("/api/v3/repos/:owner/:repository/releases/:tag") {
    val method = request.getMethod.toUpperCase
    if(method == "PATCH" || method == "DELETE"){
      import gitbucket.core.util.Implicits.request2Session
      guardApiRelease(method)
    }
  }

  before("/api/v3/repos/:owner/:repository/releases/:tag/assets") {
    if(request.getMethod.equalsIgnoreCase("POST")){
      import gitbucket.core.util.Implicits.request2Session
      guardApiRelease("POST")
    }
  }

  before("/api/v3/repos/:owner/:repository/pulls/:id/merge") {
    if(request.getMethod.equalsIgnoreCase("PUT")){
      import gitbucket.core.util.Implicits.request2Session
      val parts = pathParts
      if(parts.length >= 8){
        // /api/v3/repos/:owner/:repository/pulls/:id/merge
        val owner = parts(3)
        val repository = parts(4)
        val issueId = parts(6)
        guardPullRequestClose(owner, repository, issueId)
      }
    }
  }

  private def guardApiRelease(method: String)(implicit s: Session): Unit = {
    val parts = pathParts
    // /api/v3/repos/:owner/:repository/releases[/:tag][/assets]
    if(parts.length >= 6){
      val owner = parts(3)
      val repository = parts(4)
      val rest = parts.drop(6)
      val tag =
        if(rest.isEmpty) "new"
        else if(rest.last == "assets") rest.dropRight(1).mkString("/")
        else rest.mkString("/")
      guardAdminOnly(owner, repository, _.restrictReleasesToAdmins,
        "Only administrators can manage releases.",
        s"CI: release $tag in $owner/$repository rejected for $currentUserName — $method release management is restricted to administrators")
    }
  }

  private def guardPullRequestClose(owner: String, repository: String, issueId: String)(implicit s: Session): Unit = {
    guardAdminOnly(owner, repository, _.restrictPrCloseToAdmins,
      "Only administrators can close or merge pull requests.",
      s"CI: pull request #$issueId close/merge in $owner/$repository rejected for $currentUserName — pull request close/merge is restricted to administrators")
  }

  // API close of a pull request is PATCH /pulls/:id with state "closed" (PATCH /issues/:id is
  // not implemented by GitBucket 4.48). Guard before PullRequestService updates the issue.
  override def updatePullRequestsByApi(repository: RepositoryInfo, issueId: Int, loginAccount: Account,
                                        settings: SystemSettings, title: Option[String], body: Option[String],
                                        state: Option[String], base: Option[String])
                                       (implicit s: Session, c: JsonFormat.Context): Unit = {
    if(state.contains("closed") && !getPullRequest(repository.owner, repository.name, issueId).exists(_._1.closed)){
      guardPullRequestClose(repository.owner, repository.name, issueId.toString)
    }
    super.updatePullRequestsByApi(repository, issueId, loginAccount, settings, title, body, state, base)
  }
}
