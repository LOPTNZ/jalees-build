package jalees.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.data.*
import jalees.ui.*

private val digitsOnly = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done)
/** What was typed as a number: his own digits, Arabic or Western, and nothing else. */
fun typedNumber(s: String) = s.map { if (it in '٠'..'٩') '0' + (it - '٠') else it }.filter { it in '0'..'9' }.joinToString("").take(7)

/** A number that is typed over, with a step either side. */
@Composable fun NumberBox(value: Double, m: Modifier = Modifier, label: String, big: Boolean = true, set: (Double) -> kotlin.Unit) {
    var text by remember { mutableStateOf(Json.num(value)) }
    LaunchedEffect(value) { if ((text.toDoubleOrNull() ?: 0.0) != value) text = Json.num(value) }
    Field(text, { text = typedNumber(it); set(text.toDoubleOrNull() ?: 0.0) }, "", m, min = 48.dp, keys = digitsOnly, style = body(if (big) 20 else 17, Medium).copy(textAlign = TextAlign.Center), label = label)
}
/** Hours and minutes: 90 minutes are an hour and a half, set right in both boxes when it is next opened. */
@Composable fun TimeBoxes(minutes: Double, m: Modifier = Modifier, set: (Double) -> kotlin.Unit) {
    var h by remember { mutableStateOf(Math.floor(minutes / 60)) }; var n by remember { mutableStateOf(Math.floor(minutes % 60)) }
    LaunchedEffect(minutes) { if (h * 60 + n != Math.floor(minutes)) { h = Math.floor(minutes / 60); n = Math.floor(minutes % 60) } }
    Row(m, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        NumberBox(h, Modifier.weight(1f), "ساعات") { h = it; set(h * 60 + n) }; T("س", body(15, color = L.ink2)); NumberBox(n, Modifier.weight(1f), "دقائق") { n = it; set(h * 60 + n) }; T("د", body(15, color = L.ink2))
    }
}

/** Where he has come to, typed or stepped. */
@Composable fun PlaceBox(time: Boolean, pos: Double, total: Double?, set: (Double) -> kotlin.Unit) = if (time) TimeBoxes(pos, set = set) else Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
    Square(Ic.Minus, "أقل") { set(maxOf(0.0, pos - 1)) }; NumberBox(pos, Modifier.weight(1f), "الموضع", set = set); Square(Ic.Plus, "أكثر") { set(total?.let { minOf(it, pos + 1) } ?: (pos + 1)) } }

/** «تحديث التقدم»: where he has come to, by his own hand. */
@Composable fun ProgressSheet(id: String, close: () -> kotlin.Unit) {
    val b = Library.state.book(id) ?: return; var vi by remember { mutableIntStateOf(b.vi) }; var pos by remember { mutableDoubleStateOf(b.pos) }; var err by remember { mutableStateOf("") }
    val total = b.volumes.getOrNull(vi)?.total
    SheetPage("تحديث التقدم", close, b.title) {
        if (b.series) MenuOf({ b.volumes.mapIndexed { i, v -> Pick("المجلد ${i + 1}".tr + if (v.title.isEmpty()) "" else " · " + v.title, i == vi, plain = true) { vi = i } } }) { open -> JButton("المجلد ${vi + 1}", icon = Ic.ChevronDown, small = true, run = open) }
        T(if (b.unit.time) "وين وصلت (الوقت)" else "وين وصلت (${b.unit.label})", body(14, color = L.ink2))
        PlaceBox(b.unit.time, pos, total) { pos = it; err = "" }
        total?.let { T("من ${b.uv(it)}", body(14, color = L.ink2)) }
        if (err.isNotEmpty()) T(err, body(14, color = L.danger))
        JButton("حفظ", Modifier.fillMaxWidth(), primary = true) { err = Progress.set(b, vi, pos) ?: ""; if (err.isEmpty()) close() }
    }
}

/** «حدد موعد تبي تنهيه قبله»: a few days on, a month, or his own number of days. */
@Composable fun TargetSheet(id: String, close: () -> kotlin.Unit) {
    val b = Library.state.book(id) ?: return; val was = Words.fromIso(b.target); var days by remember { mutableDoubleStateOf(was?.let { maxOf(1.0, Math.ceil((it - now()) / DAY)) } ?: 14.0) }
    val at = now() + days * DAY; val r = Library.state.remainUnits(b)
    SheetPage("تنهيه قبل", close, b.title) {
        Seg(listOf(7.0 to "أسبوع", 14.0 to "أسبوعين", 30.0 to "شهر", 60.0 to "شهرين"), days) { days = it }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Square(Ic.Minus, "أقل") { days = maxOf(1.0, days - 1) }; NumberBox(days, Modifier.weight(1f), "أيام") { days = it.coerceIn(1.0, 3650.0) }; Square(Ic.Plus, "أكثر") { days += 1 } }
        T("يعني ".tr + Words.date(at, true) + (r?.takeIf { it > 0 && !b.unit.time }?.let { " · " + Words.cnt(Math.ceil(it / days), b.unit.forms) + " يوميًا".tr } ?: ""), body(14.5, color = L.ink2))
        JButton("حفظ", Modifier.fillMaxWidth(), primary = true) { Library.changeBook(id) { it.edit("target" to Words.dkey(at)) }; close() }
        if (was != null) JButton("شيل الموعد", Modifier.fillMaxWidth(), danger = true) { Library.changeBook(id) { it.edit("target" to "") }; close() }
    }
}
