package com.ironcoreapps.snapvault.core

import com.ironcoreapps.snapvault.data.FailureKind

/** Result of the settings screen's "Test connection". */
sealed interface ConnectionResult {
    /** Repository reachable and the account may push. */
    data class Ok(val fullName: String) : ConnectionResult

    /** Repository reachable but the token's account only has read access. */
    object ReadOnly : ConnectionResult

    /** Reachable, but the response did not say whether pushing is allowed. */
    object Unverified : ConnectionResult

    object BranchMissing : ConnectionResult

    data class Failed(val kind: FailureKind, val detail: String) : ConnectionResult
}

object ConnectionTester {

    fun run(transport: GitHubTransport, config: RepoConfig): ConnectionResult {
        val repo = interpretRepository(transport.getRepository(config))
        if (repo is ConnectionResult.Failed || repo is ConnectionResult.ReadOnly) return repo
        val branch = transport.getBranch(config)
        if (branch is Reply.Http && branch.code == 404) return ConnectionResult.BranchMissing
        return when (val outcome = ErrorClassifier.classify(branch)) {
            Outcome.Success -> repo
            is Outcome.Retry -> ConnectionResult.Failed(outcome.kind, outcome.detail)
            is Outcome.Fatal -> ConnectionResult.Failed(outcome.kind, outcome.detail)
        }
    }

    /** Reads `GET /repos/{owner}/{repo}`: HTTP status first, then `permissions.push`. */
    fun interpretRepository(reply: Reply): ConnectionResult {
        when (val outcome = ErrorClassifier.classify(reply)) {
            Outcome.Success -> Unit
            is Outcome.Retry -> return ConnectionResult.Failed(outcome.kind, outcome.detail)
            is Outcome.Fatal -> return ConnectionResult.Failed(outcome.kind, outcome.detail)
        }
        val body = (reply as Reply.Http).body
        @Suppress("UNCHECKED_CAST")
        val json = runCatching { Json.parse(body) as? Map<String, Any?> }.getOrNull()
            ?: return ConnectionResult.Unverified
        val fullName = json["full_name"] as? String ?: ""
        @Suppress("UNCHECKED_CAST")
        val permissions = json["permissions"] as? Map<String, Any?> ?: return ConnectionResult.Unverified
        return when (permissions["push"]) {
            true -> ConnectionResult.Ok(fullName)
            false -> ConnectionResult.ReadOnly
            else -> ConnectionResult.Unverified
        }
    }
}
