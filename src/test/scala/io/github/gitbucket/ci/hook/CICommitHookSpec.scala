package io.github.gitbucket.ci.hook

import org.scalatest.funsuite.AnyFunSuite

class CICommitHookSpec extends AnyFunSuite {

  import CICommitHook.shouldSkipDirectPush

  test("does not skip branch pushes when skipBranchPushBuilds is disabled") {
    assert(!shouldSkipDirectPush(skipBranchPushBuilds = false, isProtectedBranch = false))
    assert(!shouldSkipDirectPush(skipBranchPushBuilds = false, isProtectedBranch = true))
  }

  test("skips direct pushes to unprotected branches when skipBranchPushBuilds is enabled") {
    assert(shouldSkipDirectPush(skipBranchPushBuilds = true, isProtectedBranch = false))
  }

  test("still builds direct pushes to protected branches when skipBranchPushBuilds is enabled") {
    assert(!shouldSkipDirectPush(skipBranchPushBuilds = true, isProtectedBranch = true))
  }

}
