package dev.macroid.ui

import dev.macroid.shizuku.ShizukuAutoSyncStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class SetupChecklistsTest {
    @Test
    fun shizukuChecklistAdvancesThroughFourSteps() {
        assertEquals(
            listOf(ChecklistMark.PENDING, ChecklistMark.PENDING, ChecklistMark.PENDING, ChecklistMark.PENDING),
            marks(ShizukuSetupChecklist.steps(ShizukuAutoSyncStatus.DISABLED))
        )
        assertEquals(
            listOf(ChecklistMark.CURRENT, ChecklistMark.PENDING, ChecklistMark.PENDING, ChecklistMark.PENDING),
            marks(ShizukuSetupChecklist.steps(ShizukuAutoSyncStatus.NOT_INSTALLED))
        )
        assertEquals(
            listOf(ChecklistMark.COMPLETE, ChecklistMark.CURRENT, ChecklistMark.PENDING, ChecklistMark.PENDING),
            marks(ShizukuSetupChecklist.steps(ShizukuAutoSyncStatus.NOT_RUNNING))
        )
        assertEquals(
            listOf(ChecklistMark.COMPLETE, ChecklistMark.CURRENT, ChecklistMark.PENDING, ChecklistMark.PENDING),
            marks(ShizukuSetupChecklist.steps(ShizukuAutoSyncStatus.UNSUPPORTED))
        )
        assertEquals(
            listOf(ChecklistMark.COMPLETE, ChecklistMark.COMPLETE, ChecklistMark.CURRENT, ChecklistMark.PENDING),
            marks(ShizukuSetupChecklist.steps(ShizukuAutoSyncStatus.PERMISSION_REQUIRED))
        )
        assertEquals(
            listOf(ChecklistMark.COMPLETE, ChecklistMark.COMPLETE, ChecklistMark.COMPLETE, ChecklistMark.CURRENT),
            marks(ShizukuSetupChecklist.steps(ShizukuAutoSyncStatus.CONNECTING))
        )
        assertEquals(
            listOf(ChecklistMark.COMPLETE, ChecklistMark.COMPLETE, ChecklistMark.COMPLETE, ChecklistMark.CURRENT),
            marks(ShizukuSetupChecklist.steps(ShizukuAutoSyncStatus.DISCONNECTED))
        )
        assertEquals(
            listOf(ChecklistMark.COMPLETE, ChecklistMark.COMPLETE, ChecklistMark.COMPLETE, ChecklistMark.COMPLETE),
            marks(ShizukuSetupChecklist.steps(ShizukuAutoSyncStatus.ACTIVE))
        )
    }

    @Test
    fun shizukuActionMatchesCurrentStep() {
        assertEquals(ShizukuSetupAction.NONE, ShizukuSetupChecklist.action(ShizukuAutoSyncStatus.DISABLED))
        assertEquals(ShizukuSetupAction.OPEN_SHIZUKU, ShizukuSetupChecklist.action(ShizukuAutoSyncStatus.NOT_INSTALLED))
        assertEquals(ShizukuSetupAction.OPEN_SHIZUKU, ShizukuSetupChecklist.action(ShizukuAutoSyncStatus.NOT_RUNNING))
        assertEquals(ShizukuSetupAction.GRANT_PERMISSION, ShizukuSetupChecklist.action(ShizukuAutoSyncStatus.PERMISSION_REQUIRED))
        assertEquals(ShizukuSetupAction.NONE, ShizukuSetupChecklist.action(ShizukuAutoSyncStatus.CONNECTING))
        assertEquals(ShizukuSetupAction.OPEN_SHIZUKU, ShizukuSetupChecklist.action(ShizukuAutoSyncStatus.DISCONNECTED))
        assertEquals(ShizukuSetupAction.NONE, ShizukuSetupChecklist.action(ShizukuAutoSyncStatus.ACTIVE))
    }

    @Test
    fun notificationChecklistAdvancesThroughGrant() {
        assertEquals(
            listOf(ChecklistMark.CURRENT, ChecklistMark.PENDING, ChecklistMark.PENDING),
            marks(NotificationSetupChecklist.steps(mirroringEnabled = false, accessGranted = false))
        )
        assertEquals(
            listOf(ChecklistMark.COMPLETE, ChecklistMark.CURRENT, ChecklistMark.PENDING),
            marks(NotificationSetupChecklist.steps(mirroringEnabled = true, accessGranted = false))
        )
        assertEquals(
            listOf(ChecklistMark.COMPLETE, ChecklistMark.COMPLETE, ChecklistMark.COMPLETE),
            marks(NotificationSetupChecklist.steps(mirroringEnabled = true, accessGranted = true))
        )
        assertEquals(
            listOf(ChecklistMark.CURRENT, ChecklistMark.PENDING, ChecklistMark.PENDING),
            marks(NotificationSetupChecklist.steps(mirroringEnabled = false, accessGranted = true))
        )
    }

    private fun marks(steps: List<SetupChecklistStep>): List<ChecklistMark> = steps.map { it.mark }
}
