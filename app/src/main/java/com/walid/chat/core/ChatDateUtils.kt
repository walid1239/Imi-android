package com.walid.chat.core

import com.walid.chat.data.model.ChatMessage
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object ChatDateUtils {
    private val dayFormat = SimpleDateFormat("d MMMM yyyy", Locale.forLanguageTag("ar"))

    fun getDateDividerLabel(timestampMillis: Long): String {
        if (timestampMillis <= 0L) return "اليوم"
        val now = System.currentTimeMillis()
        val nowCal = Calendar.getInstance().apply { timeInMillis = now }
        val msgCal = Calendar.getInstance().apply { timeInMillis = timestampMillis }

        val isSameYear = nowCal.get(Calendar.YEAR) == msgCal.get(Calendar.YEAR)
        val nowDay = nowCal.get(Calendar.DAY_OF_YEAR)
        val msgDay = msgCal.get(Calendar.DAY_OF_YEAR)

        return when {
            isSameYear && nowDay == msgDay -> "اليوم"
            isSameYear && nowDay - msgDay == 1 -> "أمس"
            else -> dayFormat.format(Date(timestampMillis))
        }
    }

    fun isConsecutive(prevMsg: ChatMessage?, currMsg: ChatMessage): Boolean {
        if (prevMsg == null) return false
        if (prevMsg.senderUid != currMsg.senderUid) return false
        val prevTime = prevMsg.createdAt?.toDate()?.time ?: 0L
        val currTime = currMsg.createdAt?.toDate()?.time ?: 0L
        if (prevTime == 0L || currTime == 0L) return false
        return abs(currTime - prevTime) < 2 * 60 * 1000L
    }
}
