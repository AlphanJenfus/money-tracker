package com.moneytracker.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Telephony
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Formats money the Indian way: ₹1,23,456.00 */
fun inr(v: Double): String {
    val neg = v < 0
    val s = String.format(Locale.US, "%.2f", Math.abs(v))
    val parts = s.split(".")
    val intPart = parts[0]
    val last3 = if (intPart.length > 3) intPart.substring(intPart.length - 3) else intPart
    var rest = if (intPart.length > 3) intPart.substring(0, intPart.length - 3) else ""
    val sb = StringBuilder()
    while (rest.length > 2) {
        sb.insert(0, "," + rest.substring(rest.length - 2))
        rest = rest.substring(0, rest.length - 2)
    }
    sb.insert(0, rest)
    val grouped = if (sb.isEmpty()) last3 else sb.toString() + "," + last3
    return (if (neg) "-" else "") + "₹" + grouped + "." + parts[1]
}

/** A day heading in the Daily tab. */
class DayHdr(val label: String, val spent: Double, val income: Double)

/** One person's total in the Friends tab. */
class PersonRow(val name: String, val total: Double, val count: Int)

class MainActivity : Activity() {

    private lateinit var db: Db
    private val month: Calendar = Calendar.getInstance()
    private val items = ArrayList<Txn>()
    private val rows = ArrayList<Any>()
    private val adapter = TxnAdapter()
    private var mode = 0 // 0 = Month, 1 = Daily, 2 = Friends
    private val tabBtns = ArrayList<Button>()

    private lateinit var balanceText: TextView
    private lateinit var balanceSub: TextView
    private lateinit var monthText: TextView
    private lateinit var incomeText: TextView
    private lateinit var spentText: TextView
    private lateinit var catText: TextView

    private val green = Color.parseColor("#2E7D32")
    private val red = Color.parseColor("#C62828")
    private val dateFmt = SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault())
    private val dayFmt = SimpleDateFormat("EEE, dd MMM yyyy", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = Db.get(this)
        startOfMonth(month)

        val list = ListView(this)
        list.addHeaderView(buildHeader(), null, false)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, pos, _ ->
            val i = pos - list.headerViewsCount
            val r = rows.getOrNull(i)
            if (r is Txn) showTxnMenu(r)
        }
        setContentView(list)

        ensureSms()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    // ---------- small view helpers ----------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun tv(text: String, size: Float, bold: Boolean = false, color: Int = Color.BLACK): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = size
        t.setTextColor(color)
        if (bold) t.setTypeface(null, Typeface.BOLD)
        return t
    }

    private fun boxBg(color: Int): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(14).toFloat()
        return g
    }

    private fun lp(top: Int = 0, weight: Float = 0f): LinearLayout.LayoutParams {
        val p = if (weight > 0f) {
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight)
        } else {
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        p.topMargin = dp(top)
        return p
    }

    private fun startOfMonth(c: Calendar) {
        c.set(Calendar.DAY_OF_MONTH, 1)
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
    }

    private fun stat(label: String, color: Int): Pair<LinearLayout, TextView> {
        val b = LinearLayout(this)
        b.orientation = LinearLayout.VERTICAL
        b.setPadding(dp(14), dp(10), dp(14), dp(10))
        b.background = boxBg(Color.parseColor("#F5F5F5"))
        b.addView(tv(label, 12f, false, Color.GRAY))
        val v = tv("₹0.00", 18f, true, color)
        b.addView(v)
        return Pair(b, v)
    }

    private fun actionButton(label: String, action: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.setOnClickListener { action() }
        return b
    }

    private fun styleTabs() {
        for (i in tabBtns.indices) {
            val sel = i == mode
            tabBtns[i].setBackgroundColor(if (sel) green else Color.parseColor("#DDDDDD"))
            tabBtns[i].setTextColor(if (sel) Color.WHITE else Color.BLACK)
        }
    }

    private fun buildHeader(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(16), dp(16), dp(16), dp(8))
        root.addView(tv("Money Tracker", 22f, true))

        // balance card (tap to set manually)
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(dp(16), dp(14), dp(16), dp(14))
        card.background = boxBg(Color.parseColor("#E8F5E9"))
        card.setOnClickListener { askBalance() }
        card.addView(tv("Bank balance", 13f, false, Color.DKGRAY))
        balanceText = tv("—", 30f, true, green)
        balanceSub = tv("", 12f, false, Color.GRAY)
        card.addView(balanceText)
        card.addView(balanceSub)
        root.addView(card, lp(12))

        // tabs
        val tabs = LinearLayout(this)
        tabs.orientation = LinearLayout.HORIZONTAL
        val names = listOf("Month", "Daily", "Friends")
        for (i in names.indices) {
            val b = actionButton(names[i]) {
                mode = i
                styleTabs()
                refresh()
            }
            tabBtns.add(b)
            tabs.addView(b, lp(0, 1f))
        }
        styleTabs()
        root.addView(tabs, lp(12))

        // month selector
        val nav = LinearLayout(this)
        nav.orientation = LinearLayout.HORIZONTAL
        nav.gravity = Gravity.CENTER_VERTICAL
        val prev = tv("‹", 28f, true)
        prev.setPadding(dp(16), 0, dp(16), 0)
        val next = tv("›", 28f, true)
        next.setPadding(dp(16), 0, dp(16), 0)
        monthText = tv("", 16f, true)
        monthText.gravity = Gravity.CENTER
        prev.setOnClickListener { month.add(Calendar.MONTH, -1); refresh() }
        next.setOnClickListener { month.add(Calendar.MONTH, 1); refresh() }
        nav.addView(prev)
        nav.addView(monthText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        nav.addView(next)
        root.addView(nav, lp(8))

        // income / spent
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val (incBox, incTv) = stat("Income", green)
        val (spBox, spTv) = stat("Spent", red)
        incomeText = incTv
        spentText = spTv
        val p1 = lp(0, 1f)
        p1.rightMargin = dp(6)
        val p2 = lp(0, 1f)
        p2.leftMargin = dp(6)
        row.addView(incBox, p1)
        row.addView(spBox, p2)
        root.addView(row, lp(8))

        catText = tv("", 13f, false, Color.DKGRAY)
        catText.setPadding(dp(4), dp(8), dp(4), 0)
        root.addView(catText, lp(8))

        // buttons
        val btns = LinearLayout(this)
        btns.orientation = LinearLayout.HORIZONTAL
        btns.addView(actionButton("+ Add") { addManual() }, lp(0, 1f))
        btns.addView(actionButton("Import SMS") { importClicked() }, lp(0, 1f))
        btns.addView(actionButton("Test SMS") { testSms() }, lp(0, 1f))
        root.addView(btns, lp(12))

        root.addView(tv("Transactions", 15f, true), lp(14))
        return root
    }

    // ---------- showing data ----------

    private fun refresh() {
        val from = month.timeInMillis
        val nextMonth = month.clone() as Calendar
        nextMonth.add(Calendar.MONTH, 1)
        val to = nextMonth.timeInMillis

        monthText.text = SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(month.time)

        val totals = db.totals(from, to)
        incomeText.text = inr(totals.first)
        spentText.text = inr(totals.second)

        val cats = db.categoryTotals(from, to).take(5)
        catText.text = if (cats.isEmpty()) {
            "No spending recorded this month"
        } else {
            cats.joinToString("\n") { it.first + ": " + inr(it.second) }
        }
        catText.visibility = if (mode == 0) View.VISIBLE else View.GONE

        val b = db.balance()
        if (b == null) {
            balanceText.text = "—"
            balanceSub.text = "Tap here to set your bank balance"
        } else {
            balanceText.text = inr(b.first)
            balanceSub.text = "Updated " + dateFmt.format(Date(b.second)) + " · tap to edit"
        }

        items.clear()
        items.addAll(db.list(from, to))

        rows.clear()
        when (mode) {
            0 -> rows.addAll(items)
            1 -> {
                val byDay = LinkedHashMap<String, MutableList<Txn>>()
                for (t in items) {
                    val key = dayFmt.format(Date(t.ts))
                    byDay.getOrPut(key) { ArrayList() }.add(t)
                }
                for ((label, list) in byDay) {
                    var spent = 0.0
                    var income = 0.0
                    for (t in list) {
                        if (t.isDebit) spent += t.amount else income += t.amount
                    }
                    rows.add(DayHdr(label, spent, income))
                    rows.addAll(list)
                }
            }
            else -> {
                val totalsBy = LinkedHashMap<String, Double>()
                val countBy = LinkedHashMap<String, Int>()
                for (t in items) {
                    if (t.isDebit && t.category == "Friends") {
                        totalsBy[t.merchant] = (totalsBy[t.merchant] ?: 0.0) + t.amount
                        countBy[t.merchant] = (countBy[t.merchant] ?: 0) + 1
                    }
                }
                val sorted = totalsBy.entries.sortedByDescending { it.value }
                for (e in sorted) {
                    rows.add(PersonRow(e.key, e.value, countBy[e.key] ?: 0))
                }
                if (rows.isEmpty()) {
                    rows.add("No friend payments this month.\nTap a transaction > Name this payee > Friend.")
                }
            }
        }
        adapter.notifyDataSetChanged()
    }

    inner class TxnAdapter : BaseAdapter() {
        override fun getCount(): Int = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int): Long {
            val r = rows[position]
            return if (r is Txn) r.id else position.toLong()
        }

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val r = rows[position]
            val row = LinearLayout(this@MainActivity)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL

            if (r is DayHdr) {
                row.setPadding(dp(16), dp(8), dp(16), dp(8))
                row.setBackgroundColor(Color.parseColor("#EEEEEE"))
                row.addView(tv(r.label, 14f, true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                val right = LinearLayout(this@MainActivity)
                right.orientation = LinearLayout.VERTICAL
                right.gravity = Gravity.END
                if (r.spent > 0) right.addView(tv("-" + inr(r.spent), 13f, true, red))
                if (r.income > 0) right.addView(tv("+" + inr(r.income), 13f, true, green))
                row.addView(right)
            } else if (r is PersonRow) {
                row.setPadding(dp(16), dp(10), dp(16), dp(10))
                val left = LinearLayout(this@MainActivity)
                left.orientation = LinearLayout.VERTICAL
                left.addView(tv(r.name, 16f, true))
                val times = if (r.count == 1) "1 payment" else "${r.count} payments"
                left.addView(tv(times, 12f, false, Color.GRAY))
                row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(tv("-" + inr(r.total), 16f, true, red))
            } else if (r is Txn) {
                row.setPadding(dp(16), dp(10), dp(16), dp(10))
                val left = LinearLayout(this@MainActivity)
                left.orientation = LinearLayout.VERTICAL
                left.addView(tv(r.merchant, 16f, true))
                val extra = if (r.source == "MANUAL") " · manual" else ""
                left.addView(tv(r.category + " · " + dateFmt.format(Date(r.ts)) + extra, 12f, false, Color.GRAY))
                val n = r.note
                if (n != null && n.isNotEmpty()) {
                    left.addView(tv("📝 " + n, 12f, false, Color.DKGRAY))
                }
                row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

                val sign = if (r.isDebit) "-" else "+"
                row.addView(tv(sign + inr(r.amount), 16f, true, if (r.isDebit) red else green))
            } else {
                row.setPadding(dp(16), dp(16), dp(16), dp(16))
                row.addView(tv(r.toString(), 13f, false, Color.GRAY))
            }
            return row
        }
    }

    // ---------- SMS permission + import ----------

    private fun hasSms(): Boolean =
        checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED

    private fun ensureSms() {
        if (hasSms()) {
            importSms(false)
        } else {
            requestPermissions(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS), 11)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 11) return
        if (hasSms()) {
            importSms(true)
        } else {
            AlertDialog.Builder(this)
                .setTitle("SMS permission needed")
                .setMessage(
                    "The app reads your bank SMS to record spending automatically. Nothing leaves your phone.\n\n" +
                        "If Android will not let you allow it: Settings > Apps > Money Tracker > ⋮ (top right) > " +
                        "Allow restricted settings, then open the app again."
                )
                .setPositiveButton("OK", null)
                .show()
        }
    }

    private fun importClicked() {
        if (hasSms()) importSms(true) else ensureSms()
    }

    private fun importSms(verbose: Boolean) {
        Thread {
            var added = 0
            var error: String? = null
            try {
                val since = System.currentTimeMillis() - 365L * 24 * 3600 * 1000
                val cursor = contentResolver.query(
                    Telephony.Sms.Inbox.CONTENT_URI,
                    arrayOf("body", "date"),
                    "date > ?",
                    arrayOf(since.toString()),
                    "date ASC"
                )
                if (cursor != null) {
                    cursor.use { c ->
                        while (c.moveToNext()) {
                            val body = c.getString(0) ?: continue
                            val ts = c.getLong(1)
                            val parsed = SmsParser.parse(body) ?: continue
                            if (db.addFromSms(ts, body, parsed)) added++
                        }
                    }
                }
            } catch (e: Exception) {
                error = e.message
            }
            runOnUiThread {
                refresh()
                if (error != null) {
                    Toast.makeText(this, "Could not read SMS: $error", Toast.LENGTH_LONG).show()
                } else if (verbose || added > 0) {
                    Toast.makeText(this, "Imported $added new transaction(s)", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    // ---------- dialogs ----------

    private fun showTxnMenu(t: Txn) {
        AlertDialog.Builder(this)
            .setTitle(t.merchant + "  " + inr(t.amount))
            .setItems(
                arrayOf("Details (transaction ID)", "Name this payee (friend / shop)", "Add note", "Change category", "Delete")
            ) { _, which ->
                when (which) {
                    0 -> showDetails(t)
                    1 -> namePayee(t)
                    2 -> editNote(t)
                    3 -> pickCategory(t)
                    else -> confirmDelete(t)
                }
            }
            .show()
    }

    private fun showDetails(t: Txn) {
        val kind = if (t.isDebit) "Spent" else "Received"
        val msg = "Name: " + t.merchant +
            "\nType: " + kind +
            "\nAmount: " + inr(t.amount) +
            "\nDate: " + dateFmt.format(Date(t.ts)) +
            "\nCategory: " + t.category +
            "\nTransaction ID: " + (t.ref ?: "not available") +
            "\nUPI ID: " + (t.upi ?: "not available") +
            "\nNote: " + (t.note ?: "-")
        AlertDialog.Builder(this).setTitle("Details").setMessage(msg).setPositiveButton("OK", null).show()
    }

    private fun namePayee(t: Txn) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)

        val name = EditText(this)
        name.hint = "Name (e.g. Priyan or Murugan Stores)"
        name.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        if (!t.merchant.contains("@")) name.setText(t.merchant)

        val kind = RadioGroup(this)
        kind.orientation = LinearLayout.HORIZONTAL
        val rbFriend = RadioButton(this)
        rbFriend.text = "Friend / person"
        rbFriend.id = View.generateViewId()
        val rbShop = RadioButton(this)
        rbShop.text = "Shop / business"
        rbShop.id = View.generateViewId()
        kind.addView(rbFriend)
        kind.addView(rbShop)
        if (t.category == "Shopping") rbShop.isChecked = true else rbFriend.isChecked = true

        box.addView(name, lp())
        box.addView(kind, lp(8))

        val u = t.upi
        val info = if (u != null) "All payments to $u will use this name." else "Only this entry will be renamed."

        AlertDialog.Builder(this)
            .setTitle("Who is this?")
            .setMessage(info)
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val n = name.text.toString().trim()
                if (n.isEmpty()) {
                    Toast.makeText(this, "Enter a name", Toast.LENGTH_SHORT).show()
                } else {
                    val k = if (rbFriend.isChecked) "Friend" else "Shop"
                    if (u != null) {
                        db.setPayee(u, n, k)
                    } else {
                        db.rename(t.id, n)
                        if (t.isDebit) db.setCategory(t.id, if (k == "Friend") "Friends" else "Shopping")
                    }
                    refresh()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun editNote(t: Txn) {
        val et = EditText(this)
        et.hint = "e.g. Dinner with Arun and Ravi"
        et.inputType = InputType.TYPE_CLASS_TEXT
        et.setText(t.note ?: "")
        val wrap = LinearLayout(this)
        wrap.setPadding(dp(20), dp(8), dp(20), 0)
        wrap.addView(et, lp())
        AlertDialog.Builder(this)
            .setTitle("Note")
            .setView(wrap)
            .setPositiveButton("Save") { _, _ ->
                db.setNote(t.id, et.text.toString().trim())
                refresh()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickCategory(t: Txn) {
        AlertDialog.Builder(this)
            .setTitle("Category")
            .setItems(SmsParser.CATEGORIES.toTypedArray()) { _, i ->
                db.setCategory(t.id, SmsParser.CATEGORIES[i])
                refresh()
            }
            .show()
    }

    private fun confirmDelete(t: Txn) {
        AlertDialog.Builder(this)
            .setMessage("Delete this entry?")
            .setPositiveButton("Delete") { _, _ ->
                db.delete(t.id)
                refresh()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askBalance() {
        val et = EditText(this)
        et.hint = "Balance in ₹"
        et.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        val wrap = LinearLayout(this)
        wrap.setPadding(dp(20), dp(8), dp(20), 0)
        wrap.addView(et, lp())
        AlertDialog.Builder(this)
            .setTitle("Set bank balance")
            .setMessage("If your bank SMS shows the balance, it updates by itself. Otherwise enter it once and the app keeps it up to date from your transactions.")
            .setView(wrap)
            .setPositiveButton("Save") { _, _ ->
                val v = et.text.toString().toDoubleOrNull()
                if (v != null) {
                    db.setBalance(v)
                    refresh()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun addManual() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)

        val type = RadioGroup(this)
        type.orientation = LinearLayout.HORIZONTAL
        val rbExpense = RadioButton(this)
        rbExpense.text = "Expense"
        rbExpense.id = View.generateViewId()
        val rbIncome = RadioButton(this)
        rbIncome.text = "Income"
        rbIncome.id = View.generateViewId()
        type.addView(rbExpense)
        type.addView(rbIncome)
        rbExpense.isChecked = true

        val amount = EditText(this)
        amount.hint = "Amount (₹)"
        amount.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL

        val note = EditText(this)
        note.hint = "What for? (e.g. Tea, Auto fare)"
        note.inputType = InputType.TYPE_CLASS_TEXT

        val cat = Spinner(this)
        cat.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, SmsParser.CATEGORIES)

        type.setOnCheckedChangeListener { _, checkedId ->
            val want = if (checkedId == rbIncome.id) "Income" else "Food"
            cat.setSelection(SmsParser.CATEGORIES.indexOf(want))
        }

        box.addView(type, lp())
        box.addView(amount, lp())
        box.addView(note, lp())
        box.addView(cat, lp(8))

        AlertDialog.Builder(this)
            .setTitle("Add cash / manual entry")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val v = amount.text.toString().toDoubleOrNull()
                if (v == null || v <= 0.0) {
                    Toast.makeText(this, "Enter a valid amount", Toast.LENGTH_SHORT).show()
                } else {
                    val label = note.text.toString().trim().ifEmpty { "Cash" }
                    db.addManual(System.currentTimeMillis(), v, rbExpense.isChecked, label, cat.selectedItem as String)
                    month.timeInMillis = System.currentTimeMillis()
                    startOfMonth(month)
                    refresh()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun testSms() {
        val et = EditText(this)
        et.hint = "Paste a bank SMS here"
        et.minLines = 4
        et.gravity = Gravity.TOP
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        val wrap = LinearLayout(this)
        wrap.setPadding(dp(20), dp(8), dp(20), 0)
        wrap.addView(et, lp())
        AlertDialog.Builder(this)
            .setTitle("Test an SMS")
            .setView(wrap)
            .setPositiveButton("Check") { _, _ ->
                val p = SmsParser.parse(et.text.toString())
                val msg = if (p == null) {
                    "Not recognised as a bank transaction message."
                } else {
                    val kind = if (p.isDebit) "Spent" else "Received"
                    val bal = if (p.balance != null) inr(p.balance) else "not in this SMS"
                    "Type: $kind\nAmount: ${inr(p.amount)}\nPayee: ${p.merchant}\nUPI ID: ${p.upi ?: "none"}\n" +
                        "Transaction ID: ${p.ref ?: "none"}\nCategory: ${p.category}\nBalance: $bal"
                }
                AlertDialog.Builder(this).setMessage(msg).setPositiveButton("OK", null).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }
}
