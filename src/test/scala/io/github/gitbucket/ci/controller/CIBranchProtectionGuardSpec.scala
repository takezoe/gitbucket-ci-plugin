package io.github.gitbucket.ci.controller

import org.scalatest.funsuite.AnyFunSuite

class CIBranchProtectionGuardSpec extends AnyFunSuite {

  import CIBranchProtectionGuard.mergeBlockReason

  test("allows the merge when the actor may push and no status check is required") {
    assert(mergeBlockReason("sandpit", pushAllowed = true, statusCheckRequired = false, Nil, Set.empty).isEmpty)
  }

  test("blocks the merge when the actor is not allowed to push to the protected branch") {
    val reason = mergeBlockReason("sandpit", pushAllowed = false, statusCheckRequired = false, Nil, Set.empty)
    assert(reason.contains("You do not have permission to merge into sandpit (branch protection)."))
  }

  test("blocks the merge when a required status context is missing or not successful") {
    val reason = mergeBlockReason(
      branch = "sandpit",
      pushAllowed = true,
      statusCheckRequired = true,
      requiredContexts = Seq("gitbucket-ci", "lint"),
      passedContexts = Set("gitbucket-ci")
    )
    assert(reason.contains("Required status checks must pass before merging into sandpit: lint"))
  }

  test("allows the merge when every required status context passed") {
    val reason = mergeBlockReason(
      branch = "sandpit",
      pushAllowed = true,
      statusCheckRequired = true,
      requiredContexts = Seq("gitbucket-ci", "lint"),
      passedContexts = Set("gitbucket-ci", "lint")
    )
    assert(reason.isEmpty)
  }

  test("administrators bypass required status checks when Include administrators is disabled") {
    // ProtectedBranchInfo.needStatusCheck returns false for administrators unless enforceAdmins.
    val reason = mergeBlockReason(
      branch = "sandpit",
      pushAllowed = true,
      statusCheckRequired = false,
      requiredContexts = Seq("gitbucket-ci"),
      passedContexts = Set.empty
    )
    assert(reason.isEmpty)
  }

  test("required status checks with no required contexts never block") {
    val reason = mergeBlockReason(
      branch = "sandpit",
      pushAllowed = true,
      statusCheckRequired = true,
      requiredContexts = Nil,
      passedContexts = Set.empty
    )
    assert(reason.isEmpty)
  }

}
