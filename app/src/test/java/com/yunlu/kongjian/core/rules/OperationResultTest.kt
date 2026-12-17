package com.yunlu.kongjian.core.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OperationResultTest {

    @Test
    fun `success carries data and is success`() {
        val result = OperationResults.success("ok")
        assertTrue(result.isSuccess())
        assertEquals("ok", result.orElse("fallback"))
    }

    @Test
    fun `failed keeps reason and message`() {
        val result = OperationResults.failed(FailureReason.REJECTED, "系统拦截")
        assertFalse(result.isSuccess())
        val failed = result as OperationResult.Failed
        assertEquals(FailureReason.REJECTED, failed.reason)
        assertEquals("系统拦截", failed.message)
        assertEquals("fallback", result.orElse("fallback"))
    }

    @Test
    fun `fromRunCatching wraps success`() {
        val result = OperationResults.fromRunCatching { 42 }
        assertTrue(result.isSuccess())
        assertEquals(42, result.orElse(0))
    }

    @Test
    fun `fromRunCatching wraps exception as unknown`() {
        val result = OperationResults.fromRunCatching { throw IllegalStateException("boom") }
        assertFalse(result.isSuccess())
        val failed = result as OperationResult.Failed
        assertEquals(FailureReason.UNKNOWN, failed.reason)
        assertTrue(failed.message.contains("boom"))
    }
}
