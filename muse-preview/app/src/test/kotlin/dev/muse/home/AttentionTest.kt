package dev.muse.home

import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AttentionTest {
    private val ctx = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val model = AttentionModel.load(ctx)
    private fun chat(body: String, time: Long = 5) =
        MessagePreview("chat",WHATSAPP,"WhatsApp","A friend",body,time,direct=true)
    private fun decision(body: String) = chat(body).route(model,emptySet())

    @Test fun humanMessages() {
        for (text in listOf("Need help now", "Can you pick up our daughter?", "Urgent please call",
            "I need you to call me", "Hurry up we are outside")) assertEquals(text,Attention.PASS,decision(text))
        for (text in listOf("Dinner tomorrow?", "Not urgent, no rush", "Can we speak later",
            "Any news on Thursday", "नमस्ते", "Urgent? No emergency, actually"))
            assertEquals(text,Attention.SUMMARY,decision(text))
        for (text in listOf("LOL","👌","Thanks!","haha","Meme")) assertEquals(text,Attention.DISCARD,decision(text))
        assertEquals(Attention.PASS,chat("Dinner?").route(model,setOf("a friend")))
        assertEquals(Attention.SUMMARY,chat("Dinner?").copy(group=true,direct=false).route(model,setOf("A friend")))
    }

    @Test fun appAlertsAndUnknownLanguage() {
        fun app(body: String) = chat(body).copy(direct=false,name="").route(model,emptySet())
        for (body in listOf("Flash sale ends today","Urgent deal, shop now","Sally liked your picture",
            "You have 5 new followers","You may also like this series"))
            assertEquals(body,Attention.DISCARD,app(body))
        for (body in listOf("Flight canceled","Water leak detected","Your driver has arrived","Gate changed"))
            assertEquals(body,Attention.PASS,app(body))
        assertEquals(Attention.SUMMARY,app("Réunion à midi"))
        assertEquals(Attention.SUMMARY,app("Meeting moved to 2 pm"))
    }

    @Suppress("DEPRECATION")
    private fun sbn(pkg: String = WHATSAPP, body: String = "Urgent", user: UserHandle = Process.myUserHandle(),
                    channel: String = "individual_chat_defaults_6") : StatusBarNotification {
        val n = Notification.Builder(ctx,channel).setContentTitle("Friend").setContentText(body)
            .setCategory(Notification.CATEGORY_MESSAGE).build()
        return StatusBarNotification(pkg,pkg,1,null,Process.myUid(),0,0,n,user,1000L)
    }

    @Test fun codesAndIsolation() {
        assertTrue(sbn().eligible("self"))
        assertFalse(sbn(pkg="self").eligible("self"))
        assertFalse(sbn(pkg=MUSE_PACKAGE).eligible("self"))
        assertFalse(sbn(user=UserHandle.getUserHandleForUid(1000001)).eligible("self"))
        assertFalse(sbn(channel="silent_notifications_7").eligible("self"))
        assertFalse(sbn().apply { notification.category=Notification.CATEGORY_CALL }.eligible("self"))
        assertFalse(sbn().apply { notification.category=Notification.CATEGORY_ALARM }.eligible("self"))
        assertFalse(sbn().apply { notification.flags=Notification.FLAG_GROUP_SUMMARY }.eligible("self"))
        assertFalse(sbn().apply { notification.flags=Notification.FLAG_FOREGROUND_SERVICE }.eligible("self"))
        assertFalse(sbn().apply { notification.visibility=Notification.VISIBILITY_SECRET }.eligible("self"))
        val hidden = sbn(body="Do not share 123 456").preview("WhatsApp")
        assertTrue(hidden.protected)
        assertFalse(hidden.toString().contains("123"))
        assertEquals(Attention.SUMMARY,hidden.route(model,emptySet()))
    }

    @Test fun changesAndRemoval() {
        val q = ChatQueue()
        val a = chat("Call me now")
        assertTrue(q.put(a,Attention.PASS))
        assertFalse(q.put(a,Attention.PASS))
        assertFalse(q.put(chat("👍",6).copy(snippets=listOf(a.body,"👍")),Attention.DISCARD))
        assertEquals(a,q.urgent!!.message)
        q.defer(q.visible.single())
        assertTrue(q.visible.isEmpty())
        assertFalse(q.put(a,Attention.PASS))
        assertTrue(q.put(chat("Where are you?",9),Attention.SUMMARY))
        assertTrue(q.remove(a.key))
        assertTrue(q.visible.isEmpty())
    }

    @Test fun summariesGroupWithoutInventing() {
        val a = sbn(channel="group_chat_defaults_4")
        a.notification.extras.putParcelableArray(Notification.EXTRA_MESSAGES,listOf("hello","Meet today at 6?","lol").map {
            Bundle().apply { putCharSequence("text",it) }
        }.toTypedArray())
        val preview = a.preview("WhatsApp")
        assertTrue(preview.group)
        val group = ChatItem(preview,Attention.SUMMARY)
        val mail = ChatItem(chat("Weekly update").copy(pkg="mail",direct=false),Attention.SUMMARY)
        val other = mail.copy(message=mail.message.copy(key="mail2",body="Please confirm today"))
        val output = Digest.summarize(listOf(mail,group,other))
        assertEquals(2,output.size)
        assertEquals("Meet today at 6?",output.first { it.item==group }.line)
        assertEquals("Please confirm today",output.first { it.count==2 }.line)
    }

    @Test fun replayNeverInterruptsAndSilentStaysSilent() {
        val routing = MessageTriage(ctx) { NotificationManager.IMPORTANCE_LOW }
        val a = sbn()
        routing.receive(a,true)
        assertTrue(routing.queue.visible.isEmpty())
        ctx.triagePrefs.edit().putBoolean("enabled",true).commit()
        routing.receive(a,true)
        assertEquals(Attention.SUMMARY,routing.queue.visible.single().attention)
        assertTrue(ctx.alerts.activeNotifications.isEmpty())
        routing.remove(a.key)
        assertTrue(routing.queue.visible.isEmpty())
        assertFalse(ctx.triagePrefs.all.toString().contains("Urgent"))
    }

    @Test fun boundedAndUnknownsRecoverable() {
        val queue = ChatQueue()
        queue.put(chat("Help"),Attention.PASS)
        repeat(125) { queue.put(chat("Hello").copy(key="d$it"),Attention.SUMMARY) }
        assertEquals(64,queue.visible.size)
        assertEquals("Help",queue.visible.first().message.body)
        assertTrue(queue.put(chat("Thanks",15),Attention.DISCARD))
        assertNull(queue["chat"])
    }

    @Test fun bypassRemovesOnlyAllowedItemsAndNeverRealerts() {
        var bypass = true
        val routing = MessageTriage(ctx) { if (bypass) null else NotificationManager.IMPORTANCE_DEFAULT }
        ctx.triagePrefs.edit().putBoolean("enabled",true).commit()
        val whatsapp = sbn(body="Dinner tomorrow?")
        val telegram = sbn(pkg="org.telegram.messenger",body="Meet tomorrow?")
        val business = sbn(pkg="com.whatsapp.w4b",body="Please review tomorrow")
        routing.receive(whatsapp,true)
        routing.receive(telegram,true)
        assertTrue(routing.queue.visible.isEmpty())
        bypass = false
        for (item in listOf(whatsapp,telegram,business)) routing.receive(item,true)
        assertEquals(3,routing.queue.visible.size)
        routing.removeBypassed { it == whatsapp.key || it == telegram.key }
        assertEquals(business.key,routing.queue.visible.single().message.key)
        assertTrue(ctx.alerts.activeNotifications.isEmpty())
        routing.receive(telegram,true)
        assertNotNull(routing.queue[telegram.key])
    }
}
