package jalees.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import jalees.app.*
import jalees.base.*
import jalees.browse.TopBar
import jalees.data.*
import jalees.gemini.Gemini
import jalees.gemini.Voice
import jalees.library.*
import jalees.notes.NotebookLook
import jalees.notes.Real
import jalees.novels.*
import jalees.reader.ChapterPictures
import jalees.reading.Reading
import jalees.reading.SessionChip
import jalees.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// «الإعدادات» (Settings.swift, SettingsPages.swift): a search over every setting, then seven topics in three groups, each a page of its own with a line saying how it is set; beside the list on a wide screen.

enum class Topic(val title: String, val icon: ImageVector, val hue: Hue) {
    Looks("المظهر واللغة", Ic.Brush, Hue.Violet), Shelves("المكتبة", Ic.Shelf, Hue.Teal), Reading("القراءة والدفتر", Ic.Book, Hue.Amber), Novels("الروايات", Ic.Globe, Hue.Blue), Aloud("القراءة الصوتية", Ic.Wave, Hue.Coral), Data("الخصوصية والبيانات", Ic.Shield, Hue.Green), Server("السيرفر", Ic.Server, Hue.Slate);
    /** how it is set now */
    val line: String get() { val s = Library.state.settings; return when (this) { Looks -> listOf((mapOf("light" to "فاتح", "dark" to "داكن")[s.theme] ?: "حسب الجهاز").tr, (Look.accents.firstOrNull { it.first == s.accent }?.second ?: "زمردي").tr, if (Lang.english) "English" else "العربية").joinToString(" · ")
        Shelves -> (mapOf("shelf" to "رفوف", "grid" to "شبكة")[s.view] ?: "دائري").tr + if (s.view == "grid") " · " + "{} أعمدة".put("${s.cols}") else ""; Reading -> s.raw.obj("remind").let { if (it.bool("on")) "التذكير".tr + " " + it.str("time", "21:00") else "التذكير مطفأ".tr }; Novels -> if (NewChapters.background) "يفحص الجديد بالخلفية" else "يفحص الجديد لما تفتح جليس"
        Aloud -> if (Gemini.keys.isEmpty()) "صوت الجوال" else if (Voice.engine == Voice.Engine.Gemini) "Gemini · " + Voice.name else Voice.engine.title; Data -> if (Lock.on) "القفل مفعّل" else "القفل مطفأ"; Server -> jalees.novels.Server.url.let { u -> if (u.isEmpty()) "غير مربوط" else u.substringAfter("://").substringBefore(":") } } }
    companion object { val groups = listOf("جليس" to listOf(Looks, Shelves), "القراءة" to listOf(Reading, Novels, Aloud), "بياناتك" to listOf(Data, Server)) }
}

/** every setting: its name, the words it may be looked for by, its page and card */
class Entry(val id: String, val title: String, val topic: Topic, val section: String, val words: String)
object Entries { val all = listOf(
    Entry("theme", "الوضع", Topic.Looks, "المظهر", "فاتح داكن ليلي نهاري الوان dark light mode theme"), Entry("accent", "اللون الأساسي", Topic.Looks, "المظهر", "لون زمردي نيلي برقوقي كهرماني color accent"), Entry("fs", "حجم الخط", Topic.Looks, "المظهر", "خط كبير صغير متوسط نص font text size"), Entry("lang", "لغة جليس", Topic.Looks, "اللغة · Language", "لغه عربي انجليزي english arabic language"),
    Entry("view", "طريقة العرض", Topic.Shelves, "العرض", "دائري رفوف شبكه عرض carousel shelf grid view"), Entry("carStyle", "شكل الدوران", Topic.Shelves, "العرض", "مكدس اغلفه مائله دوار carousel stack flow"), Entry("cols", "أعمدة الشبكة", Topic.Shelves, "العرض", "اعمده شبكه grid columns"), Entry("cover", "على الغلاف", Topic.Shelves, "على الغلاف", "نسبه التقدم نجوم تقييم شاره صوتي الكتروني محمل غلاف cover badge stars progress"), Entry("shelf", "شكل الرف والإضاءة", Topic.Shelves, "الرف", "رف خشب اضاءه كعب led shelf wood spine"), Entry("dims", "تعديل أبعاد الكتاب", Topic.Shelves, "الرف", "ابعاد مقابض اشرطه سنتيمتر حجم size dimensions"), Entry("gbKey", "مفتاح Google Books", Topic.Shelves, "إضافة الكتب", "جوجل مفتاح بحث google books key api"),
    Entry("sound", "الصوت الافتراضي", Topic.Reading, "الجلسة", "صوت مطر مقهى موقد امواج جلسه sound rain"), Entry("sessCover", "غلاف الكتاب خلفية للجلسة", Topic.Reading, "الجلسة", "خلفيه جلسه غلاف session cover"), Entry("wake", "إبقاء الشاشة مضاءة أثناء الجلسة", Topic.Reading, "الجلسة", "شاشه مضاءه قفل نوم screen awake"), Entry("remind", "ذكّرني بالقراءة", Topic.Reading, "التذكير اليومي", "تذكير اشعار تنبيه وقت يومي reminder notification"), Entry("nb", "الدفتر الحقيقي", Topic.Reading, "الدفتر", "شكل الدفتر غلاف ورق فهرس فواصل تقليب صفحات لون notebook cover paper"), Entry("spoilers", "إخفاء الحرق", Topic.Reading, "الدفتر", "حرق مراجعه اقتباس spoiler"), Entry("review", "طريقة مراجعة الكلمات", Topic.Reading, "الدفتر", "مراجعه كلمات تكرار متباعد words review srs"), Entry("marks", "أسماء ألوان التظليل", Topic.Reading, "الدفتر", "تظليل الوان اسماء معلومه مضحك highlight colors names"), Entry("infoColors", "ألوان المعلومات", Topic.Reading, "الدفتر", "معلومه نوع لون عالم قوه منظمه حدث تلميح info colors"),
    Entry("bg", "أفحص الفصول الجديدة بالخلفية", Topic.Novels, "الفصول الجديدة", "تحديثات فصول جديده خلفيه بطاريه updates background"), Entry("repo", "مستودع المواقع", Topic.Novels, "المواقع", "مواقع تعريفات مستودع sites repository"), Entry("pics", "صور الفصول", Topic.Novels, "المساحة على الجوال", "صور فصول مساحه تخزين مسح pictures images storage space"),
    Entry("engine", "القارئ", Topic.Aloud, "القارئ", "قراءه صوتيه صوت gemini تشكيل جوال voice read aloud tts"), Entry("keys", "مفاتيح Gemini", Topic.Aloud, "مفاتيح Gemini", "مفتاح جيميناي حد يومي gemini key quota"), Entry("cache", "الصوت المحفوظ", Topic.Aloud, "الصوت المحفوظ", "مساحه صوت محفوظ cache storage"),
    Entry("lock", "قفل جليس", Topic.Data, "القفل", "قفل بصمه وجه رمز خصوصيه fingerprint lock privacy"), Entry("backup", "تصدير نسخة احتياطية", Topic.Data, "النسخ الاحتياطي", "نسخه احتياطيه تصدير ملفات backup export"), Entry("restore", "استعادة نسخة", Topic.Data, "النسخ الاحتياطي", "استعاده نسخه استيراد restore import"), Entry("reset", "ابدأ من الصفر", Topic.Data, "البداية من جديد", "حذف مسح كل شي تجريبيه reset delete demo"), Entry("server", "سيرفرك", Topic.Server, "الاتصال", "سيرفر رابط رمز توكن ارشيف متابعه تخزين server token archive"))
    /** what has every word typed, in its name, its words or its place, in Arabic or English */
    fun search(q: String): List<Entry> { val w = Words.norm(q).split(" ").filter { it.isNotEmpty() }; if (w.isEmpty()) return emptyList(); return all.filter { e -> val hay = Words.norm(listOf(e.title, e.words, e.section, e.topic.title, e.title.tr, e.section.tr, e.topic.title.tr).joinToString(" ")); w.all { it in hay } } } }

/** Where he is in the settings. */
@Stable object SettingsNav { var wide = false; var picked by mutableStateOf(Topic.Looks); var focus by mutableStateOf<String?>(null); var turn by mutableIntStateOf(0); var query by mutableStateOf("")
    fun open(t: Topic, at: String? = null) { if (Nav.tab != Tab.Settings) Nav.go(Tab.Settings); if (wide) { picked = t; focus = at; turn++ } else Nav.push(Page("set:${t.name}:${at ?: ""}") { TopicPage(t, at, false) }, Tab.Settings) }
    fun page(title: String, what: @Composable ColumnScope.() -> Unit) = Nav.push(Page("set:$title") { Frame(title, false, what) }, Tab.Settings) }

@Composable fun SettingsTab() { Language.turn; BoxWithConstraints(Modifier.fillMaxSize().background(L.bg)) { val wide = maxWidth > 760.dp; SideEffect { SettingsNav.wide = wide }; val side = maxWidth * 0.36f; if (!wide) Root(false) else Row { Box(Modifier.width(side.coerceIn(300.dp, 380.dp))) { Root(true) }; Box(Modifier.width(1.dp).fillMaxHeight().background(L.line)); Box(Modifier.weight(1f)) { key(SettingsNav.picked, SettingsNav.turn) { TopicPage(SettingsNav.picked, SettingsNav.focus, true) } } } } }

@Composable private fun Root(split: Boolean) { val l = L; val st = rememberScrollState(); val last = remember { intArrayOf(Nav.again) }; LaunchedEffect(Nav.again) { if (Nav.again != last[0]) { last[0] = Nav.again; st.animateScrollTo(0) } }; NewChapters.turn; Voice.turn
    Column(Modifier.fillMaxSize().verticalScroll(st).padding(top = LocalInsets.current.top + 8.dp, bottom = 130.dp + LocalInsets.current.bottom), horizontalAlignment = Alignment.CenterHorizontally) { Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(24.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { Row(Modifier.heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { T("الإعدادات", display(28, Bold), Modifier.semantics { heading() }, 1); SessionChip() }; Field(SettingsNav.query, { SettingsNav.query = it }, "ابحث في الإعدادات", icon = Ic.Search, clear = true, ground = l.surface, label = "ابحث في الإعدادات") }
        if (SettingsNav.query.isBlank()) for ((t, g) in Topic.groups) FormSection(t) { g.forEachIndexed { i, x -> val on = split && SettingsNav.picked == x; Box(Modifier.background(if (on) l.primary.copy(alpha = 0.13f) else androidx.compose.ui.graphics.Color.Transparent).semantics { selected = on }) { ActionRow(x.title, x.line, x.icon, x.hue, chevron = !split, last = i == g.size - 1) { host.tick(); SettingsNav.open(x) } } } }
        else { val hits = Entries.search(SettingsNav.query); if (hits.isEmpty()) T("ما لقيت إعداد بهذا الاسم. جرّب كلمة ثانية.", body(15, color = l.ink2)) else FormSection("النتائج") { hits.forEachIndexed { i, e -> ActionRow(e.title, e.topic.title.tr + " · " + e.section.tr, e.topic.icon, e.topic.hue, chevron = !split, last = i == hits.size - 1) { host.tick(); SettingsNav.open(e.topic, e.id) } } } }
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) { Plain("جَليس".tr + " " + host.version, body(13, color = l.ink2)); Plain("أعزُّ مكانٍ في الدُّنى سرجُ سابحٍ ... وخيرُ جليسٍ في الزمانِ كتابُ", quote(13.5, color = l.ink2), align = TextAlign.Center) } } }
    Box(Modifier.fillMaxWidth().height(LocalInsets.current.top).background(l.bg)) }

@Composable private fun Frame(title: String, inline: Boolean, what: @Composable ColumnScope.() -> Unit) { val l = L; Column(Modifier.fillMaxSize().background(l.bg)) { if (inline) Spacer(Modifier.height(LocalInsets.current.top)) else TopBar(title)
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(top = 12.dp, bottom = 130.dp + LocalInsets.current.bottom), horizontalAlignment = Alignment.CenterHorizontally) { Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(24.dp)) { if (inline) T(title, display(24, Bold), Modifier.padding(top = 8.dp).semantics { heading() }); what() } } } }

private val LocalFocus = compositionLocalOf<String?> { null }
/** a setting the search can open its page at: brought into sight, and lit for a moment */
@Composable private fun At(key: String, what: @Composable () -> Unit) { val here = LocalFocus.current == key; val r = remember { BringIntoViewRequester() }; val lit = remember { Animatable(0f) }; if (here) LaunchedEffect(Unit) { delay(350); r.bringIntoView(); lit.animateTo(0.16f, tween(250)); delay(1600); lit.animateTo(0f, tween(600)) }; Box(Modifier.bringIntoViewRequester(r).background(L.primary.copy(alpha = lit.value))) { what() } }

@Composable fun TopicPage(t: Topic, at: String?, inline: Boolean) = CompositionLocalProvider(LocalFocus provides at) { Frame(t.title, inline) { when (t) { Topic.Looks -> Looks(); Topic.Shelves -> Shelves(); Topic.Reading -> ReadingPage(); Topic.Novels -> NovelsPage(); Topic.Aloud -> with(Voice) { Settings() }; Topic.Data -> DataPage(); Topic.Server -> ServerPage() } } }

/** a setting with a few choices: its row says the chosen one, pressed it lists them */
@Composable fun <V> Choice(title: String, options: List<Pair<V, String>>, value: V, sub: String? = null, last: Boolean = false, set: (V) -> Unit) = MenuOf({ options.map { (v, n) -> Pick(n, v == value) { host.tick(); set(v) } } }, Modifier.fillMaxWidth()) { open -> Cell(last = last, m = Modifier.pressRow(run = open)) { RowTitle(title, sub, Modifier.weight(1f)); T(options.firstOrNull { it.first == value }?.second ?: "", body(14.5, color = L.ink2), lines = 1); Icon(Ic.ChevronDown, 14, L.ink2) } }
private fun set(k: String, v: Any?) = Library.set(k to v)
@Composable private fun raw() = Library.state.settings.raw

@Composable private fun Looks() { val s = Library.state.settings; val l = L
    FormSection("المظهر") { At("theme") { Choice("الوضع", listOf("system" to "حسب الجهاز", "light" to "فاتح", "dark" to "داكن"), s.theme) { set("theme", it) } }
        At("accent") { Cell { Column(Modifier.padding(vertical = 10.dp), Arrangement.spacedBy(10.dp)) { RowTitle("اللون الأساسي", Look.accents.firstOrNull { it.first == s.accent }?.second); Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { for ((k, n) in Look.accents) { val on = s.accent == k; val c = Look.of(s.edit("accent" to k), l.dark).primary; Box(Modifier.press(label = n) { host.tick(); set("accent", k) }.semantics { selected = on }.size(44.dp), Alignment.Center) { Box(Modifier.size(36.dp).clip(CircleShape).background(c)); if (on) { Box(Modifier.size(42.dp).border(2.dp, l.ink, CircleShape)) } } } } } } }
        At("fs") { Choice("حجم الخط", listOf("s" to "صغير", "m" to "متوسط", "l" to "كبير"), s.fs, last = true) { set("fs", it) } } }
    FormSection("اللغة · Language", "أسماء الكتب والروايات والمواقع وما كتبته أنت تبقى كما هي.") { At("lang") { Choice("لغة جليس", listOf(false to "العربية", true to "English"), Lang.english, last = true) { Language.set(it) } } } }

@Composable private fun Shelves() { val s = Library.state.settings; val show = s.show; fun shown(k: String, v: Boolean) { set("show", show.with(k to v)) }
    FormSection("العرض", "تقدر تغيّرها كمان من زر العرض في رأس المكتبة.") { At("view") { Choice("طريقة العرض", listOf("carousel" to "دائري", "shelf" to "رفوف", "grid" to "شبكة"), s.view) { if (it != "shelf" && ShelfEdit.on) ShelfEdit.leave(); set("view", it) } }
        At("carStyle") { Choice("شكل الدوران", listOf("stack" to "مكدّس", "flow" to "أغلفة مائلة"), s.carStyle, "في العرض الدائري") { set("carStyle", it) } }; At("cols") { Choice("أعمدة الشبكة", listOf(2 to "2", 3 to "3", 4 to "4"), s.cols, "في عرض الشبكة", true) { set("cols", it) } } }
    At("cover") { FormSection("على الغلاف") { ToggleRow("نسبة التقدم", show.bool("prog")) { shown("prog", it) }; ToggleRow("التقييم بالنجوم", show.bool("stars")) { shown("stars", it) }; ToggleRow("شارة الصوتي والإلكتروني", show.bool("badge")) { shown("badge", it) }; ToggleRow("شارة الفصول المحمّلة", show.bool("dl", true), "سهم، وعدد المحمّل اللي ما قرأته", last = true) { shown("dl", it) } } }
    FormSection("الرف") { At("shelf") { ActionRow("شكل الرف والإضاءة", "الخشب، الإضاءة، شارات الكعب، اتجاه عنوانه", chevron = true) { Over.sheet { ShelfLookSheet(it) } } }; At("dims") { Choice("تعديل أبعاد الكتاب", listOf("handles" to "سحب المقابض", "sliders" to "أشرطة تمرير"), s.raw.str("dimMode", "handles"), "القياسات بالسنتيمتر متاحة في الحالتين.", true) { set("dimMode", it) } } }
    At("gbKey") { FormSection("إضافة الكتب", "البحث يشتغل بدونه من Goodreads وأبجد وOpen Library. Google Books بدون مفتاح يرفض أغلب الطلبات لأن حدّه المجاني المشترك يخلص بسرعة. لو تبي نتائجه، سوّ مفتاحًا مجانيًا لـ «Books API» من Google Cloud والصقه هنا.") { Column(Modifier.padding(14.dp), Arrangement.spacedBy(8.dp)) { RowTitle("مفتاح Google Books (اختياري)"); Latin { Field(s.raw.str("gbKey"), { set("gbKey", it.trim()) }, "AIza…", label = "مفتاح Google Books", keys = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false)) } } } } }
/** an address or a key: left to right whatever the app's language */
@Composable fun Latin(what: @Composable () -> Unit) = CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr, what)

@Composable private fun ReadingPage() { val s = Library.state.settings; val r = s.raw; val rem = r.obj("remind")
    FormSection("الجلسة") { At("sound") { Choice("الصوت الافتراضي", Reading.sounds, r.str("sound", "rain")) { set("sound", it) } }; At("sessCover") { ToggleRow("غلاف الكتاب خلفية للجلسة", r.bool("sessCover")) { set("sessCover", it) } }; At("wake") { ToggleRow("إبقاء الشاشة مضاءة أثناء الجلسة", r.bool("wake", true), last = true) { set("wake", it); Reading.awake() } } }
    FormSection("التذكير اليومي") { val on = rem.bool("on"); At("remind") { ToggleRow("ذكّرني بالقراءة", on, "إشعار في الوقت اللي تختاره، وما يجيك إذا حققت هدفك ذاك اليوم", last = !on) { v -> Reminder.set("on" to v); if (v) host.mayTell { if (!it) Toasts.shared.say("اسمح لجليس بالإشعارات من إعدادات الجوال") } } }
        if (on) { val t = rem.str("time", "21:00"); ActionRow("الوقت", value = "\u2066$t\u2069", last = true) { val p = t.split(":").map { it.toIntOrNull() ?: 0 }; host.pickTime(p.getOrElse(0) { 21 }, p.getOrElse(1) { 0 }) { h, m -> Reminder.set("time" to "%02d:%02d".format(java.util.Locale.US, h, m)) } } } }
    FormSection("الدفتر") { At("nb") { ToggleRow("الدفتر الحقيقي", Real.on, "دفتري يصير دفتر له غلاف، وصفحاته تتقلب. إذا طفيته يرجع دفترك مثل ما كان") { NotebookLook.turn(it) } }; if (Real.on) ActionRow("شكل الدفتر", NotebookLook.styles.first { it.first == Real.style }.second, chevron = true) { NotebookLook.open() }; At("spoilers") { ToggleRow("إخفاء الحرق", r.bool("spoilers", true), "موت الشخصية، والاقتباسات والأفكار والمراجعات اللي علّمتها «فيها حرق»، تظهر مغطّاة حتى تضغط عليها") { set("spoilers", it) } }
        val srs = r.str("review", "srs"); At("review") { Choice("طريقة مراجعة الكلمات", listOf("simple" to "عادية", "srs" to "تكرار متباعد"), srs, if (srs == "srs") "كل كلمة ترجع لك بعد مدة تطول كلما عرفتها، وتقصر كلما صعبت عليك." else "تمر على كل الكلمات بترتيب عشوائي وتعلّم اللي عرفتها.") { set("review", it) } }
        val names = r.obj("markLabels"); val named = MarkColor.entries.map { names.str(it.key).trim() }.filter { it.isNotEmpty() }; At("marks") { ActionRow("أسماء ألوان التظليل", if (named.isEmpty()) "سمّ كل لون بمعنى تختاره" else named.joinToString(" · "), chevron = true) { markNames() } }; At("infoColors") { ActionRow("ألوان المعلومات", "كل نوع معلومة بلون في النص", chevron = true, last = true) { infoColors() } } } }
@Composable private fun Dot(c: MarkColor, size: Int) = Box(Modifier.size(size.dp).clip(CircleShape).background(hex(c.hex)))
/** «أسماء ألوان التظليل»: what each colour means to him, shown in the reader and the notebook */
fun markNames() = SettingsNav.page("أسماء ألوان التظليل") { FormSection(note = "لكل لون معنى تختاره، مثل «معلومة» أو «مضحك»، ويظهر اسمه في القارئ وفي دفترك.") { val names = raw().obj("markLabels"); MarkColor.entries.forEachIndexed { i, c -> Cell(last = i == MarkColor.entries.size - 1) { Dot(c, 22); Field(names.str(c.key), { v -> set("markLabels", names.with(c.key to v.take(24)).filterValues { it != "" }) }, c.plain, Modifier.weight(1f), label = c.plain, ground = androidx.compose.ui.graphics.Color.Transparent) } } } }
/** «ألوان المعلومات»: the colour each kind of «معلومة» is highlighted in (yellow stays the plain highlight's) */
fun infoColors() = SettingsNav.page("ألوان المعلومات") { val l = L; val s = Library.state.settings; FormSection(note = "المعلومة اللي تحفظها من النص تنظلّل فيه بلون نوعها. الأصفر يبقى للتظليل العادي والملاحظة.") { InfoType.entries.forEachIndexed { i, t -> Cell(last = i == InfoType.entries.size - 1) { Column(Modifier.padding(vertical = 10.dp), Arrangement.spacedBy(8.dp)) { T(t.label, body(15.5, Medium)); FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { for (c in MarkColor.entries) if (c != MarkColor.Yellow) { val on = t.chosen(s) == c; Box(Modifier.press(label = t.label.tr + ": " + c.plain.tr) { host.tick(); set("infoColors", s.raw.obj("infoColors").with(t.key to c.key)) }.semantics { selected = on }.size(40.dp), Alignment.Center) { Dot(c, 28); if (on) Box(Modifier.size(36.dp).border(2.5.dp, l.ink, CircleShape)) } } } } } } } }

@Composable private fun NovelsPage() { NewChapters.turn; var pics by remember { mutableStateOf<Long?>(null) }; LaunchedEffect(Unit) { pics = withContext(Dispatchers.IO) { ChapterPictures.bytes } }; var bg by remember { mutableStateOf(NewChapters.background) }
    FormSection("الفصول الجديدة", "التنبيه لكل رواية من جرس صفحتها: مع كل فصل، أو لما يتجمع عدد تختاره.") { At("bg") { ToggleRow("أفحص الفصول الجديدة بالخلفية", bg, "الجوال يحدد الوقت، مرة بالساعة بالأكثر. لو حسيت إنه ياكل بطارية طفّه، ويبقى الفحص لما تفتح جليس أو تسحب قائمة التحديثات", last = true) { bg = it; NewChapters.background = it } } }
    FormSection("المواقع", "اضغط مطوّلًا على موقع لتسجيل الدخول فيه، لو كان يطلب حساب أو يتحقق إنك مو روبوت.") { At("repo") { ActionRow("مستودع المواقع", "تعريفات المواقع اللي يقرأ منها جليس", chevron = true, last = true) { Over.sheet(tall = true) { SiteRepoSheet(it) } } } }
    FormSection("المساحة على الجوال", "الصور اللي يحطها المترجم داخل الفصل. لو مسحتها ترجع لحالها لما تفتح الفصل ومعك نت.") { val n = pics ?: 0; At("pics") { ActionRow("صور الفصول", if (n > 0) "اضغط عشان تمسحها" else "ما فيه صور محفوظة", value = pics?.let(Offline::size), last = true) { if (n > 0) Over.ask("تمسح صور الفصول من الجوال؟", yes = "امسح") { ChapterPictures.clear(); pics = 0 } } } } }

@Composable private fun DataPage() { val st = Library.state
    FormSection("القفل") { val on = Lock.on; At("lock") { ToggleRow("قفل جليس بالبصمة أو رمز الجوال", on, "يتغطى أول ما تطلع منه، ويفتح ببصمتك أو رمز الجوال", last = !on) { Lock.turn(it) } }; if (on) Choice("يتقفل", listOf(0 to "فورًا", 60 to "بعد دقيقة", 300 to "بعد 5 دقائق"), Lock.grace, last = true) { Lock.grace = it } }
    FormSection("النسخ الاحتياطي", "بياناتك محفوظة في جوالك داخل التطبيق. صدّر نسخة احتياطية لمكان تختاره أول بأول، عشان لو حذفت التطبيق ترجعها. فيها مكتبتك ودفترك وصوره، ومكانك في كل رواية وسجلك، وشكل قارئك وقواعده وترجماتك. ما فيها الفصول المحمّلة، ولا مفاتيحك.") { At("backup") { ActionRow("تصدير نسخة احتياطية", icon = Ic.Export, hue = Hue.Green) { Backups.save() } }; At("restore") { ActionRow("استعادة نسخة", "من ملف صدّرته من جَليس في الآيفون أو الأندرويد، وتحل محل بياناتك الحالية", Ic.Import, Hue.Green, last = true) { Backups.pick() } } }
    FormSection("البداية من جديد") { if (st.demo) Cell { T("الكتب الحالية تجريبية. إذا جهزت تبدأ بكتبك، امسحها بزر «ابدأ من الصفر».", body(14), Modifier.padding(vertical = 10.dp), line = 1.6f) } else if (host.demo) ActionRow("إرجاع البيانات التجريبية", icon = Ic.Sparkle, hue = Hue.Amber) { Backups.sample() }; At("reset") { ActionRow("ابدأ من الصفر", "تنحذف الكتب والجلسات والملاحظات، والإعدادات تبقى", Ic.Trash, danger = true, last = true) { Over.sheet { ResetSheet(it) } } } } }
@Composable fun ResetSheet(close: () -> Unit) = SheetPage("ابدأ من الصفر", close) { T("تنحذف كل الكتب والجلسات والملاحظات والصور والروايات المحمّلة. الإعدادات والإنجازات تبقى.", body(15), line = 1.6f); Hint("إذا تبي تحتفظ فيها، صدّر نسخة احتياطية أول."); JButton("احذف كل شيء", Modifier.fillMaxWidth(), danger = true, icon = Ic.Trash) { close(); Backups.reset() }; JButton("تراجع", Modifier.fillMaxWidth()) { close() } }
