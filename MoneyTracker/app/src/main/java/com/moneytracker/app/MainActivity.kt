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

class MainActivity : Activity() {

    private lateinit var db: Db
    private val month: Calendar = Calendar.getInstance()
    private val items = ArrayList<Txn>()
    private val adapter = TxnAdapter()

    private lateinit var balanceText: TextView
    private lateinit var balanceSub: TextView
    private lateinit var monthText: TextView
    private lateinit var incomeText: TextView
    private lateinit var spentText: TextView
    private lateinit var catText: TextView

    private val green = Color.parseColor("#2E7D32")
    private val red = Color.parseColor("#C62828")
    private val dateFmt = SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = Db.get(this)
        startOfMonth(month)

        val list = ListView(this)
        list.addHeaderView(buildHeader(), null, false)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, pos, _ ->
            val i = pos - list.headerViewsCount
            if (i >= 0 && i < items.size) showTxnMenu(items[i])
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
        root.addView(nav, lp(12))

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
        adapter.notifyDataSetChanged()
    }

    inner class TxnAdapter : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int): Long = items[position].id

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val t = items[position]
            val row = LinearLayout(this@MainActivity)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(16), dp(10), dp(16), dp(10))

            val left = LinearLayout(this@MainActivity)
            left.orientation = LinearLayout.VERTICAL
            left.addView(tv(t.merchant, 16f, true))
            val extra = if (t.source == "MANUAL") " · manual" else ""
            left.addView(tv(t.category + " · " + dateFmt.format(Date(t.ts)) + extra, 12f, false, Color.GRAY))
            row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            val sign = if (t.isDebit) "-" else "+"
            row.addView(tv(sign + inr(t.amount), 16f, true, if (t.isDebit) red else green))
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
            .setItems(arrayOf("Change category", "Delete")) { _, which ->
                if (which == 0) pickCategory(t) else confirmDelete(t)
            }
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
                    "Type: $kind\nAmount: ${inr(p.amount)}\nMerchant: ${p.merchant}\nCategory: ${p.category}\nBalance: $bal"
                }
                AlertDialog.Builder(this).setMessage(msg).setPositiveButton("OK", null).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }
}
