package com.example.hesabdar

import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.provider.Telephony
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Calendar
import java.util.Locale

data class TransactionItem(
    val id: Long = 0,
    val amount: Long,
    val type: String,
    val bankName: String,
    val balance: Long?,
    val category: String,
    val timestamp: Long,
    val rawMessage: String,
    val uniqueHash: String
)

object JalaliDateUtils {
    fun formatTimestamp(timestamp: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = timestamp }
        val gy = cal.get(Calendar.YEAR)
        val gm = cal.get(Calendar.MONTH) + 1
        val gd = cal.get(Calendar.DAY_OF_MONTH)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val min = cal.get(Calendar.MINUTE)
        val (jy, jm, jd) = gregorianToJalali(gy, gm, gd)
        return String.format(Locale.US, "%04d/%02d/%02d - %02d:%02d", jy, jm, jd, hour, min).toPersianDigits()
    }

    private fun gregorianToJalali(gy: Int, gm: Int, gd: Int): Triple<Int, Int, Int> {
        val gdm = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        val gy2 = if (gm > 2) (gy + 1) else gy
        var days = 355666 + (365 * gy) + ((gy2 + 3) / 4) - ((gy2 + 99) / 100) + ((gy2 + 399) / 400) + gd + gdm[gm - 1]
        var jy = -1595 + (33 * (days / 12053))
        days %= 12053
        jy += 4 * (days / 1461)
        days %= 1461
        if (days > 365) {
            jy += (days - 1) / 365
            days = (days - 1) % 365
        }
        val jm = if (days < 186) 1 + (days / 31) else 7 + ((days - 186) / 30)
        val jd = 1 + if (days < 186) (days % 31) else ((days - 186) % 30)
        return Triple(jy, jm, jd)
    }
}

fun String.toPersianDigits(): String {
    val persian = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')
    var out = this
    for (i in 0..9) out = out.replace(('0' + i), persian[i])
    return out
}

fun Long.formatMoney(isToman: Boolean): String {
    val displayValue = if (isToman) this / 10 else this
    val formatted = String.format(Locale.US, "%,d", displayValue).toPersianDigits()
    return if (isToman) "$formatted تومان" else "$formatted ریال"
}

object BankSmsParser {
    private val knownBanks = listOf(
        "ملت", "ملی", "بلو", "سامان", "پاسارگاد", "صادرات", "تجارت", "سپه",
        "کشاورزی", "رفاه", "مسکن", "پارسیان", "اقتصاد نوین", "رسالت", "مهر ایران",
        "آینده", "شهر", "گردشگری", "سینا", "دی", "ویپاد", "کارآفرین"
    )

    private fun normalizeDigits(text: String): String {
        val persian = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')
        val arabic = charArrayOf('٠', '١', '٢', '٣', '٤', '٥', '٦', '٧', '٨', '٩')
        var res = text
        for (i in 0..9) res = res.replace(persian[i], '0' + i).replace(arabic[i], '0' + i)
        return res.replace("،", ",")
    }

    fun parse(sender: String, rawBody: String, timestamp: Long): TransactionItem? {
        return try {
            val body = normalizeDigits(rawBody)
            if (body.contains("رمز") || body.contains("پویا") || body.contains("کد تایید") || body.contains("محرمانه")) return null

            val hasBankIndicators = (body.contains("مانده") || body.contains("موجودی") || body.contains("ریال")) &&
                    (body.contains("حساب") || body.contains("کارت") || body.contains("برداشت") ||
                            body.contains("واریز") || body.contains("خرید") || body.contains("بانک") || body.contains("بلو"))
            if (!hasBankIndicators) return null

            val detectedBank = knownBanks.firstOrNull { body.contains(it) }?.let {
                if (it == "بلو" || it == "ویپاد") it else "بانک $it"
            } ?: sender

            val isExpense = body.contains("برداشت") || body.contains("خرید") || body.contains("کاهش") ||
                    body.contains("پرداخت") || Regex("""[\d,]+\s*-|-\s*[\d,]{4,}""").containsMatchIn(body)
            val isIncome = body.contains("واریز") || body.contains("افزایش") || body.contains("نشست") ||
                    body.contains("سود") || Regex("""[\d,]+\s*\+|\+\s*[\d,]{4,}""").containsMatchIn(body)

            val type = when {
                isIncome && !body.contains("برداشت") -> "INCOME"
                isExpense -> "EXPENSE"
                else -> return null
            }

            val balanceMatch = Regex("""(?:مانده|موجودی)[^\d\n]{0,15}([\d,]+)""").find(body)
            val balance = balanceMatch?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull()

            val bodyWithoutBalance = body.lines().filterNot { it.contains("مانده") || it.contains("موجودی") }.joinToString("\n")
            val patterns = listOf(
                Regex("""(?:مبلغ|برداشت|واریز|خرید|انتقال|کاهش|افزایش)[^\d\n]{0,20}([\d,]{4,})"""),
                Regex("""(?:[+-]\s*([\d,]{4,})|([\d,]{4,})\s*[+-])"""),
                Regex("""([\d,]{4,})\s*ریال""")
            )

            var amount: Long? = null
            for (regex in patterns) {
                val m = regex.find(bodyWithoutBalance)
                if (m != null) {
                    val numStr = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }
                    amount = numStr?.replace(",", "")?.toLongOrNull()
                    if (amount != null && amount >= 1000L) break
                }
            }
            if (amount == null || amount < 1000L) return null

            TransactionItem(
                amount = amount,
                type = type,
                bankName = detectedBank,
                balance = balance,
                category = if (type == "INCOME") "درآمد / واریزی" else "خرید روزانه",
                timestamp = timestamp,
                rawMessage = rawBody.trim(),
                uniqueHash = "${timestamp / 10000}_${amount}_$type"
            )
        } catch (e: Exception) {
            null
        }
    }
}

class DatabaseHelper private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "hesabdar.db", null, 1) {

    private val _transactions = MutableStateFlow<List<TransactionItem>>(emptyList())
    val transactions: StateFlow<List<TransactionItem>> = _transactions

    init { refreshList() }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE transactions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                amount INTEGER NOT NULL,
                type TEXT NOT NULL,
                bank_name TEXT NOT NULL,
                balance INTEGER,
                category TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                raw_message TEXT NOT NULL,
                unique_hash TEXT UNIQUE NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun insertTransaction(item: TransactionItem): Boolean {
        val values = ContentValues().apply {
            put("amount", item.amount)
            put("type", item.type)
            put("bank_name", item.bankName)
            if (item.balance != null) put("balance", item.balance) else putNull("balance")
            put("category", item.category)
            put("timestamp", item.timestamp)
            put("raw_message", item.rawMessage)
            put("unique_hash", item.uniqueHash)
        }
        val rowId = writableDatabase.insertWithOnConflict("transactions", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        if (rowId != -1L) {
            refreshList()
            return true
        }
        return false
    }

    fun updateCategory(id: Long, newCategory: String) {
        val values = ContentValues().apply { put("category", newCategory) }
        writableDatabase.update("transactions", values, "id = ?", arrayOf(id.toString()))
        refreshList()
    }

    fun deleteTransaction(id: Long) {
        writableDatabase.delete("transactions", "id = ?", arrayOf(id.toString()))
        refreshList()
    }

    fun importInboxSms(context: Context): Int {
        var addedCount = 0
        try {
            val cursor = context.contentResolver.query(
                Uri.parse("content://sms/inbox"),
                arrayOf("address", "body", "date"),
                null, null, "date DESC"
            )
            cursor?.use {
                val addrIdx = it.getColumnIndexOrThrow("address")
                val bodyIdx = it.getColumnIndexOrThrow("body")
                val dateIdx = it.getColumnIndexOrThrow("date")
                var readCount = 0
                while (it.moveToNext() && readCount < 400) {
                    readCount++
                    val sender = it.getString(addrIdx) ?: "نامشخص"
                    val body = it.getString(bodyIdx) ?: continue
                    val date = it.getLong(dateIdx)
                    val parsed = BankSmsParser.parse(sender, body, date)
                    if (parsed != null && insertTransaction(parsed)) addedCount++
                }
            }
        } catch (_: Exception) {}
        return addedCount
    }

    private fun refreshList() {
        val list = mutableListOf<TransactionItem>()
        val cursor = readableDatabase.rawQuery("SELECT * FROM transactions ORDER BY timestamp DESC", null)
        cursor.use {
            while (it.moveToNext()) {
                val balIdx = it.getColumnIndexOrThrow("balance")
                list.add(
                    TransactionItem(
                        id = it.getLong(it.getColumnIndexOrThrow("id")),
                        amount = it.getLong(it.getColumnIndexOrThrow("amount")),
                        type = it.getString(it.getColumnIndexOrThrow("type")),
                        bankName = it.getString(it.getColumnIndexOrThrow("bank_name")),
                        balance = if (it.isNull(balIdx)) null else it.getLong(balIdx),
                        category = it.getString(it.getColumnIndexOrThrow("category")),
                        timestamp = it.getLong(it.getColumnIndexOrThrow("timestamp")),
                        rawMessage = it.getString(it.getColumnIndexOrThrow("raw_message")),
                        uniqueHash = it.getString(it.getColumnIndexOrThrow("unique_hash"))
                    )
                )
            }
        }
        _transactions.value = list
    }

    companion object {
        @Volatile private var INSTANCE: DatabaseHelper? = null
        fun getInstance(context: Context): DatabaseHelper =
            INSTANCE ?: synchronized(this) { INSTANCE ?: DatabaseHelper(context).also { INSTANCE = it } }
    }
}

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
            if (messages.isNullOrEmpty()) return
            val fullBody = StringBuilder()
            var sender = "بانک"
            var timestamp = System.currentTimeMillis()
            for (sms in messages) {
                sender = sms.displayOriginatingAddress ?: sender
                fullBody.append(sms.displayMessageBody ?: "")
                if (sms.timestampMillis > 0) timestamp = sms.timestampMillis
            }
            val transaction = BankSmsParser.parse(sender, fullBody.toString(), timestamp)
            if (transaction != null) {
                DatabaseHelper.getInstance(context).insertTransaction(transaction)
            }
        }
    }
}
