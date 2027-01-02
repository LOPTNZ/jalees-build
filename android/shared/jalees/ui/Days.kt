package jalees.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import jalees.base.*
import java.util.Calendar
import java.util.GregorianCalendar

// Days are picked, not typed: a month at a time, its week beginning on Sunday as his does.

/** A day on a row of a form: pressed, its month opens. [none]: it may be left without one. */
@Composable fun DayRow(title: String, day: Double?, m: Modifier = Modifier, none: Boolean = false, max: Double? = null, set: (Double?) -> Unit) =
    Row(m.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        T(title, body(15.5), Modifier.weight(1f))
        Box(Modifier.press { Over.sheet { c -> DaySheet(title, day, max, c, set) } }.clip(Corner.small).background(L.surface2).heightIn(min = 36.dp).padding(horizontal = 12.dp), Alignment.Center) { T(if (day == null) "اختر اليوم" else Words.date(day, year = true), body(15, Medium, if (day == null) L.primary else L.ink), lines = 1) }
        if (none && day != null) Box(Modifier.press(label = "بدون تاريخ") { set(null) }.size(32.dp, 44.dp), Alignment.Center) { Icon(Ic.CloseCircle, 20, L.ink2) }
    }

@Composable fun DaySheet(title: String, day: Double?, max: Double?, close: () -> Unit, set: (Double?) -> Unit) {
    val start = remember { cal(day ?: now()) }
    var y by remember { mutableIntStateOf(start.get(Calendar.YEAR)) }; var mo by remember { mutableIntStateOf(start.get(Calendar.MONTH)) }; var years by remember { mutableStateOf(false) }
    fun step(n: Int) { val c = GregorianCalendar(y, mo + n, 1); y = c.get(Calendar.YEAR); mo = c.get(Calendar.MONTH) }
    SheetPage(title, close, gap = 10) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(backward, "الشهر اللي قبله") { if (years) y -= 12 else step(-1) }
            Row(Modifier.weight(1f).press { years = !years }, Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { T(if (years) "$y" else Words.month(mo) + " $y", display(18)); Icon(if (years) Ic.ChevronUp else Ic.ChevronDown, 16, L.ink2) }
            RoundButton(onward, "الشهر اللي بعده") { if (years) y += 12 else step(1) }
        }
        if (years) { val first = y - 7; for (r in 0..3) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for (c in 0..2) { val v = first + r * 3 + c; Cellet("$v", v == y, false, true, Modifier.weight(1f)) { y = v; years = false } } } }
        else {
            Row(Modifier.fillMaxWidth()) { for (d in Words.weekLetters()) T(d, body(12.5, color = L.ink2), Modifier.weight(1f), align = TextAlign.Center) }
            val lead = GregorianCalendar(y, mo, 1).get(Calendar.DAY_OF_WEEK) - 1; val n = GregorianCalendar(y, mo, 1).getActualMaximum(Calendar.DAY_OF_MONTH)
            val on = day?.let(Words::dkey); val today = Words.dkey(now())
            for (r in 0 until 6) Row(Modifier.fillMaxWidth().height(44.dp)) { for (c in 0..6) { val d = r * 7 + c - lead + 1
                if (d !in 1..n) Spacer(Modifier.weight(1f)) else { val key = "%04d-%02d-%02d".format(java.util.Locale.US, y, mo + 1, d); val at = Words.fromIso(key)!!
                    Cellet("$d", key == on, key == today, max == null || at <= max, Modifier.weight(1f).fillMaxHeight().padding(2.dp)) { set(at); close() } } } }
            if (on != today) JButton("اليوم", Modifier.fillMaxWidth(), small = true) { set(Words.fromIso(today)); close() }
        }
    }
}
@Composable private fun Cellet(s: String, on: Boolean, mark: Boolean, may: Boolean, m: Modifier, run: () -> Unit) = Box(m.press(may) { host.tick(); run() }.clip(Corner.small).background(if (on) L.primary else androidx.compose.ui.graphics.Color.Transparent)
    .then(if (mark && !on) Modifier.border(1.dp, L.primary, Corner.small) else Modifier).heightIn(min = 40.dp).semantics { selected = on }, Alignment.Center) { Plain(s, body(16, if (on) Semi else Regular, if (on) L.onPrimary else if (may) L.ink else L.ink2.copy(alpha = 0.4f)), lines = 1, align = TextAlign.Center) }
private fun cal(ms: Double) = GregorianCalendar().apply { timeInMillis = ms.toLong() }
