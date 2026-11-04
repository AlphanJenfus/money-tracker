package com.moneytracker.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

/** Runs automatically every time an SMS arrives, even when the app is closed. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return

        // long messages arrive in parts: join the parts from the same sender
        val bySender = LinkedHashMap<String, StringBuilder>()
        for (m in msgs) {
            val who = m.originatingAddress ?: "?"
            bySender.getOrPut(who) { StringBuilder() }.append(m.messageBody ?: "")
        }

        val now = System.currentTimeMillis()
        val db = Db.get(context)
        for ((_, sb) in bySender) {
            val body = sb.toString()
            val parsed = SmsParser.parse(body) ?: continue
            db.addFromSms(now, body, parsed)
        }
    }
}
