package io.github.gitbucket.ci.controller

import gitbucket.core.controller.ControllerBase
import gitbucket.core.model.Profile.profile.blockingApi._
import gitbucket.core.service.{AccountService, RepositoryService}
import io.github.gitbucket.ci.model.CIConfig
import io.github.gitbucket.ci.service.CIService
import org.slf4j.LoggerFactory

/**
 * Pre-action guards for the per-repository admin-only switches. Rejection happens before the
 * route performs any change, so no database row, file, merge or build is created.
 */
trait CIAdminGuard { self: ControllerBase with CIService with AccountService with RepositoryService =>

  private lazy val guardLogger = LoggerFactory.getLogger(getClass)

  protected def guardAdminOnly(owner: String, repository: String, restricted: CIConfig => Boolean,
                               message: String, logMessage: => String)(implicit s: Session): Unit = {
    context.loginAccount.foreach { account =>
      if(!account.isAdmin && loadCIConfig(owner, repository).exists(restricted)){
        guardLogger.info(logMessage)
        val path = request.getRequestURI.substring(request.getContextPath.length)
        if(path.startsWith("/api/")){
          response.setContentType("application/json; charset=utf-8")
          halt(403, s"""{"message":"$message"}""")
        }else{
          response.setContentType("text/html; charset=utf-8")
          halt(403, s"<html><body><h1>403 Forbidden</h1><p>$message</p></body></html>")
        }
      }
    }
  }

  /** Path segments of the current request below the context path, without empty segments. */
  protected def pathParts: Seq[String] =
    request.getRequestURI.substring(request.getContextPath.length).split("/").filter(_.nonEmpty).toSeq

  protected def currentUserName: String =
    context.loginAccount.map(_.userName).getOrElse("")
}
