package dev.muse.home

import android.app.Activity
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.os.Process
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import android.service.notification.ZenPolicy
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QuietModeTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

    @Test fun policyRetainsCallsAndAlarmsAndSuppressesVisualInterruptions() {
        with(essentialsPolicy()) {
            assertEquals(ZenPolicy.STATE_ALLOW, priorityCategoryAlarms)
            assertEquals(ZenPolicy.STATE_ALLOW, priorityCategoryCalls)
            assertEquals(ZenPolicy.PEOPLE_TYPE_ANYONE, priorityCallSenders)
            assertEquals(ZenPolicy.STATE_ALLOW, priorityCategoryMedia)
            for (category in listOf(priorityCategoryMessages,priorityCategoryConversations,
                priorityCategoryReminders,priorityCategoryEvents,priorityCategorySystem,
                visualEffectAmbient,visualEffectBadge,visualEffectPeek,visualEffectNotificationList,
                visualEffectFullScreenIntent,visualEffectLights,visualEffectStatusBar)) {
                assertEquals(ZenPolicy.STATE_DISALLOW,category)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun source(channel: String = "aura_action_required", pkg: String = MUSE_PACKAGE,
                       user: UserHandle = Process.myUserHandle(), flags: Int = 0): StatusBarNotification {
        val n = Notification.Builder(activity,channel).setContentText("Private message").build()
        n.flags = flags
        return StatusBarNotification(pkg,pkg,1,null,Process.myUid(),0,0,n,user,10L)
    }

    @Test fun onlyNativePersonalMuseRequestsQualify() {
        assertTrue(source().isReview())
        assertFalse(source(pkg="other.app").isReview())
        assertFalse(source(user=UserHandle.getUserHandleForUid(1000001)).isReview())
        assertFalse(source(flags=Notification.FLAG_GROUP_SUMMARY).isReview())
        assertFalse(source(flags=Notification.FLAG_FOREGROUND_SERVICE).isReview())
        for (id in listOf("aura_conversations","aura_notifications","aura_approval_suggestions",
            "aura_task_updates",REVIEW_CHANNEL)) assertFalse(source(id).isReview())
    }

    @Test fun onePrivateReviewWithoutApprovalControls() {
        val tap = PendingIntent.getActivity(activity,1,Intent(activity,Activity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val n = activity.reviewAlert(ReviewTarget(10L,tap))
        assertEquals(REVIEW_CHANNEL,n.channelId)
        assertEquals(Notification.VISIBILITY_PRIVATE,n.visibility)
        assertEquals(tap,n.contentIntent)
        assertEquals("Review in Muse",n.extras.getString(Notification.EXTRA_TITLE))
        assertTrue(n.actions.isNullOrEmpty())
        assertTrue(n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertTrue(n.flags and Notification.FLAG_AUTO_CANCEL != 0)
    }
}
