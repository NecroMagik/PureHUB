package com.necromagik.purehub.core.privilege

import org.junit.Assert.*
import org.junit.Test

class PrivilegeSnapshotTest {
    @Test fun absentBinderCannotGrant() { assertEquals(PrivilegeStatus.UNAVAILABLE, PrivilegeSnapshot.classify(false, true).status) }
    @Test fun missingPermission() { assertEquals(PrivilegeStatus.PERMISSION_REQUIRED, PrivilegeSnapshot.classify(true, false).status) }
    @Test fun shellIdentity() { assertEquals(ShizukuIdentity.SHELL, PrivilegeSnapshot.classify(true, true, 2000).identity) }
    @Test fun rootIdentity() { assertEquals(ShizukuIdentity.ROOT, PrivilegeSnapshot.classify(true, true, 0).identity) }
    @Test fun otherIdentity() { assertEquals(ShizukuIdentity.OTHER, PrivilegeSnapshot.classify(true, true, 123).identity) }
    @Test fun disconnectedIsNotReady() { assertFalse(PrivilegeSnapshot(PrivilegeStatus.DISCONNECTED).ready) }
    @Test fun unknownFailsClosed() { assertEquals(PrivilegeMode.ANDROID, PrivilegeSnapshot(PrivilegeStatus.UNKNOWN).mode) }
}
