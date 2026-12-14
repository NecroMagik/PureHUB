package com.necromagik.purehub.core

import org.junit.Assert.*
import org.junit.Test

class PureCoreTest {
    @Test fun successMapsValue() {
        assertEquals(PureResult.Success(4), PureResult.Success(2).map { it * 2 })
    }
    @Test fun failureDoesNotInvokeTransform() {
        val result: PureResult<Int> = PureResult.Failure(PureError(PureErrorCode.TIMEOUT, "timeout"))
        assertSame(result, result.map { error("must not execute") })
    }
    @Test fun absentBinderIsUnavailable() {
        assertEquals(PrivilegeState.UNAVAILABLE, PureCapabilities.classifyShizuku(false, false))
        assertEquals(PrivilegeState.UNAVAILABLE, PureCapabilities.classifyShizuku(false, true))
    }
    @Test fun liveBinderRequiresPermission() {
        assertEquals(PrivilegeState.PERMISSION_REQUIRED, PureCapabilities.classifyShizuku(true, false))
    }
    @Test fun liveBinderWithPermissionIsGranted() {
        assertEquals(PrivilegeState.GRANTED, PureCapabilities.classifyShizuku(true, true))
    }
}
