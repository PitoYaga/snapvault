package com.ironcoreapps.snapvault.core

import com.ironcoreapps.snapvault.data.FailureKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionTesterTest {

    private val transport = FakeTransport()

    private fun repoBody(push: Any?) =
        "{\"full_name\":\"octo/vault\",\"permissions\":{\"admin\":false,\"push\":$push,\"pull\":true}}"

    @Test
    fun pushPermissionMeansOk() {
        transport.repositoryReply = Reply.Http(200, repoBody(true))
        assertEquals(ConnectionResult.Ok("octo/vault"), ConnectionTester.run(transport, TEST_CONFIG))
    }

    @Test
    fun noPushPermissionIsReadOnly() {
        transport.repositoryReply = Reply.Http(200, repoBody(false))
        assertEquals(ConnectionResult.ReadOnly, ConnectionTester.run(transport, TEST_CONFIG))
    }

    @Test
    fun missingPermissionsObjectIsUnverifiedNotAFailure() {
        transport.repositoryReply = Reply.Http(200, "{\"full_name\":\"octo/vault\"}")
        assertEquals(ConnectionResult.Unverified, ConnectionTester.run(transport, TEST_CONFIG))
    }

    @Test
    fun badTokenAndMissingRepositoryAreReportedWithTheirKind() {
        transport.repositoryReply = Reply.Http(401, "{\"message\":\"Bad credentials\"}")
        assertEquals(FailureKind.BAD_TOKEN, (ConnectionTester.run(transport, TEST_CONFIG) as ConnectionResult.Failed).kind)
        transport.repositoryReply = Reply.Http(404, "{\"message\":\"Not Found\"}")
        assertEquals(FailureKind.NOT_FOUND, (ConnectionTester.run(transport, TEST_CONFIG) as ConnectionResult.Failed).kind)
    }

    @Test
    fun networkProblemIsReported() {
        transport.repositoryReply = Reply.NetworkError("unreachable")
        val result = ConnectionTester.run(transport, TEST_CONFIG) as ConnectionResult.Failed
        assertEquals(FailureKind.NETWORK, result.kind)
    }

    @Test
    fun aMissingBranchIsReportedEvenWhenPushIsAllowed() {
        transport.repositoryReply = Reply.Http(200, repoBody(true))
        transport.branchReply = Reply.Http(404, "{\"message\":\"Branch not found\"}")
        assertEquals(ConnectionResult.BranchMissing, ConnectionTester.run(transport, TEST_CONFIG))
    }

    @Test
    fun garbageBodyDoesNotCrash() {
        assertTrue(ConnectionTester.interpretRepository(Reply.Http(200, "<html>")) is ConnectionResult.Unverified)
    }
}
