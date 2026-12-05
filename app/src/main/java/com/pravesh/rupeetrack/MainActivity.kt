@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.pravesh.rupeetrack

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Telephony
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

private val Inr: NumberFormat = NumberFormat.getCurrencyInstance(Locale("en", "IN"))
private val zone = ZoneId.systemDefault()
private val green = Color(0xFF005D3B)
private val mint = Color(0xFFE3F4EA)
private val ink = Color(0xFF15211A)
private val categories = listOf(
    "Food & dining", "Groceries", "Transport", "Fuel", "Rent & utilities", "Shopping",
    "Bills & recharge", "Health", "Education", "Entertainment", "Travel", "Insurance",
    "Family", "EMI & loans", "Gifts & charity", "Personal care", "Cash withdrawal", "Other"
)
private val investmentCategories = listOf("Mutual funds", "Stocks", "EPF/PPF/NPS", "Fixed deposit", "Gold", "Crypto", "Other investment")
private val incomeCategories = listOf("Salary", "Business income", "Freelance", "Interest", "Dividends", "Refund", "Rental income", "Gift received", "Other income")

enum class EntryType { EXPENSE, INVESTMENT, INCOME, TRANSFER }

data class Entry(
    val id: String,
    val amount: Double,
    val category: String,
    val note: String,
    val date: Long,
    val type: EntryType,
    val source: String = "Manual",
    val account: String = ""
)

class EntryStore(context: Context) {
    private val prefs = context.getSharedPreferences("rupee_track_entries", Context.MODE_PRIVATE)
    fun theme() = prefs.getString("theme", "System") ?: "System"
    fun setTheme(value: String) { prefs.edit().putString("theme", value).apply() }
    fun ignored() = prefs.getStringSet("ignored_sms", emptySet())?.toSet() ?: emptySet()
    fun ignore(id: String) { if (id.startsWith("sms-")) prefs.edit().putStringSet("ignored_sms", ignored() + id).apply() }
    fun read(): List<Entry> = prefs.getString("entries", "")!!.lineSequence().mapNotNull { line ->
        val pieces = line.split("|", limit = 8)
        if (pieces.size < 7) null else runCatching {
            val note = unescape(pieces[3]); val source = unescape(pieces[6])
            Entry(pieces[0], pieces[1].toDouble(), unescape(pieces[2]), note, pieces[4].toLong(), EntryType.valueOf(pieces[5]), source, if (pieces.size == 8) unescape(pieces[7]) else if (source == "SMS import") accountFromSms(note) else "")
        }.getOrNull()
    }.toList()

    fun save(entries: List<Entry>) {
        prefs.edit().putString("entries", entries.joinToString("\n") { e ->
            listOf(e.id, e.amount, escape(e.category), escape(e.note), e.date, e.type.name, escape(e.source), escape(e.account)).joinToString("|")
        }).apply()
    }
    private fun escape(value: String) = value.replace("%", "%25").replace("|", "%7C").replace("\n", " ")
    private fun unescape(value: String) = value.replace("%7C", "|").replace("%25", "%")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { RupeeTrackApp(EntryStore(applicationContext), applicationContext) }
    }
}

@Composable
private fun RupeeTrackApp(store: EntryStore, context: Context) {
    var entries by remember { mutableStateOf(store.read()) }
    // Detail contents are transient; avoid restoring a detail page without its selection.
    var screen by remember { mutableIntStateOf(0) }
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Entry?>(null) }
    var deleting by remember { mutableStateOf<Entry?>(null) }
    var theme by remember { mutableStateOf(store.theme()) }
    val dark = if (theme == "System") isSystemInDarkTheme() else theme == "Dark"
    var month by remember { mutableStateOf(LocalDate.now().withDayOfMonth(1)) }
    var message by remember { mutableStateOf<String?>(null) }
    var detailTitle by remember { mutableStateOf<String?>(null) }
    var detailEntries by remember { mutableStateOf<List<String>?>(null) }
    var detailParent by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    fun openDetail(title: String, selected: List<Entry>, parent: Int) { detailTitle = title; detailEntries = selected.map { it.id }; detailParent = parent; screen = 3 }
    BackHandler(enabled = screen == 3) { screen = detailParent }
    fun add(newEntry: Entry) { entries = (entries.filterNot { it.id == newEntry.id } + newEntry).sortedByDescending { it.date }; store.save(entries) }
    val importSms = {
        if (!importing) {
            importing = true
            val knownIds = entries.map { it.id }.toSet() + store.ignored()
            scope.launch {
                val result = runCatching { withContext(Dispatchers.IO) { SmsImporter.importLastYear(context, knownIds) } }
                result.onSuccess { imported ->
                    val existingNow = entries.map { it.id }.toSet() + store.ignored()
                    val fresh = imported.entries.filterNot { it.id in existingNow }
                    if (fresh.isNotEmpty()) { entries = (entries + fresh).sortedByDescending { it.date }; store.save(entries) }
                    message = if (fresh.isEmpty()) "No new debit messages were recognised." else "Imported ${fresh.size} transaction(s). Please review their categories."
                }.onFailure { message = "Couldn't read SMS. Check permission and try again." }
                importing = false
            }
        }
    }
    val smsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) importSms() else message = "SMS permission was not granted. You can always add entries manually."
    }

    MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = Color(0xFF91E5D4), secondary = Color(0xFFABC9FB), surface = Color(0xFF192B39), background = Color(0xFF0B1523), surfaceVariant = Color(0xFF304552)) else lightColorScheme(primary = Color(0xFF006B69), secondary = Color(0xFF405E9D), surface = Color(0xFFF6FAFF), background = Color(0xFFE5F1F3), surfaceVariant = Color(0xFFD6E6E8), onSurface = Color(0xFF172C39))) {
        val background = if (dark) listOf(Color(0xFF111B37), Color(0xFF123B43), Color(0xFF11182B)) else listOf(Color(0xFFDCE9FF), Color(0xFFDAF4ED), Color(0xFFEDE5FC))
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(background))) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = { CenterAlignedTopAppBar(colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Color.Transparent), title = { Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("RUPEETRACK", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold); Text("YOUR MONEY, CLEARLY", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }, actions = { TextButton(onClick = { theme = when (theme) { "System" -> "Dark"; "Dark" -> "Light"; else -> "System" }; store.setTheme(theme) }) { Text(theme) } }) },
            floatingActionButton = { ExtendedFloatingActionButton(onClick = { showAdd = true }, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, icon = { Text("+", style = MaterialTheme.typography.titleLarge) }, text = { Text("Add entry", fontWeight = FontWeight.SemiBold) }) },
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = .90f)) {
                    listOf("Dashboard", "Entries", "Insights").forEachIndexed { index, title ->
                        NavigationBarItem(selected = screen == index, onClick = { screen = index }, icon = { Text(if (index == 0) "⌂" else if (index == 1) "≡" else "◔") }, label = { Text(title) })
                    }
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when (screen) {
                    0 -> Dashboard(entries, month, importing, onMonthChange = { month = month.plusMonths(it.toLong()) }, onDetail = { title, selected -> openDetail(title, selected, 0) }, onImport = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED) importSms() else smsPermission.launch(Manifest.permission.READ_SMS)
                    })
                    1 -> EntryList(entries, onEdit = { editing = it }, onDelete = { deleting = it })
                    2 -> Insights(entries, onDetail = { title, selected -> openDetail(title, selected, 2) })
                    else -> Column { TextButton(onClick = { screen = detailParent }) { Text(if (detailParent == 2) "‹ Insights" else "‹ Dashboard") }; Text(detailTitle ?: "Transactions", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge); EntryList(entries.filter { it.id in (detailEntries ?: emptyList()) }, onEdit = { editing = it }, onDelete = { deleting = it }) }
                }
            }
        }
        }
        message?.let { text -> AlertDialog(onDismissRequest = { message = null }, title = { Text("SMS import") }, text = { Text(text) }, confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } }) }
        if (showAdd || editing != null) AddEntryDialog(initial = editing, existingCategories = entries.map { it.category }.distinct(), onDismiss = { showAdd = false; editing = null }, onSave = { add(it); showAdd = false; editing = null })
        deleting?.let { entry -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete entry?") }, text = { Text("Delete ${Inr.format(entry.amount)} from ${entry.category}?") }, confirmButton = { TextButton(onClick = { store.ignore(entry.id); entries = entries.filterNot { it.id == entry.id }; store.save(entries); deleting = null }) { Text("Delete") } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }) }
    }
}

@Composable private fun Dashboard(entries: List<Entry>, month: LocalDate, importing: Boolean, onMonthChange: (Int) -> Unit, onDetail: (String, List<Entry>) -> Unit, onImport: () -> Unit) {
    val current = entries.filter { dateOf(it.date).year == month.year && dateOf(it.date).month == month.month }
    val spent = current.filter { it.type == EntryType.EXPENSE }.sumOf { it.amount }
    val invested = current.filter { it.type == EntryType.INVESTMENT }.sumOf { it.amount }
    val income = current.filter { it.type == EntryType.INCOME }.sumOf { it.amount }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(top = 16.dp, bottom = 96.dp)) {
        item { Column { Text("Your overview", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold); Text("A clear view of your money", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        item { GlassCard { Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) { TextButton(onClick = { onMonthChange(-1) }) { Text("‹", style = MaterialTheme.typography.headlineSmall) }; Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); TextButton(onClick = { onMonthChange(1) }) { Text("›", style = MaterialTheme.typography.headlineSmall) } } } }
        item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SummaryCard("Spent", spent, Color(0xFFFFECEA), Modifier.weight(1f).clickable { onDetail("Spending · ${month.format(DateTimeFormatter.ofPattern("MMM yyyy"))}", current.filter { it.type == EntryType.EXPENSE }) }); SummaryCard("Invested", invested, mint, Modifier.weight(1f).clickable { onDetail("Investments · ${month.format(DateTimeFormatter.ofPattern("MMM yyyy"))}", current.filter { it.type == EntryType.INVESTMENT }) })
        } }
        item { SummaryCard("Income", income, Color(0xFFEAF2FF), Modifier.fillMaxWidth().clickable { onDetail("Income · ${month.format(DateTimeFormatter.ofPattern("MMM yyyy"))}", current.filter { it.type == EntryType.INCOME }) }) }
        item { GlassCard {
            Column(Modifier.padding(18.dp)) { Text("Bring your spending together", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Spacer(Modifier.height(4.dp)); Text("Import bank messages from the past 12 months. Your SMS stays on this device.", style = MaterialTheme.typography.bodySmall); Spacer(Modifier.height(12.dp)); Button(onClick = onImport, enabled = !importing) { Text(if (importing) "Importing…" else "Import bank SMS") }
            }
        } }
        item { Text("This month by category", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        val expense = current.filter { it.type == EntryType.EXPENSE }
        if (expense.isEmpty()) item { EmptyState("No expenses yet", "Add an entry or import payment SMS to see your breakdown.") }
        else { items(expense.groupBy { it.category }.mapValues { it.value.sumOf { e -> e.amount } }.entries.sortedByDescending { it.value }) { (cat, amount) -> Box(Modifier.clickable { onDetail("$cat · ${month.format(DateTimeFormatter.ofPattern("MMM yyyy"))}", expense.filter { it.category == cat }) }.padding(vertical = 4.dp)) { CategoryRow("$cat  ›", amount, spent) } } }
        item { Text("Accounts & cards", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        item { Text("Based on SMS hints and your edits. Tap to review.", style = MaterialTheme.typography.bodySmall) }
        val accountGroups = current.groupBy { it.account.ifBlank { "Unassigned" } }.toList().sortedBy { it.first }
        items(accountGroups) { (account, group) -> GlassCard(Modifier.fillMaxWidth().clickable { onDetail("$account · ${month.format(DateTimeFormatter.ofPattern("MMM yyyy"))}", group) }) { Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) { Text("$account  ›", Modifier.weight(1f), fontWeight = FontWeight.SemiBold); Text(Inr.format(group.filter { it.type == EntryType.EXPENSE }.sumOf { it.amount })) } } }
        item { Text("Review imports: transfers, card bill payments and duplicate alerts may inflate spending. Edit an entry and mark transfers as Transfer.", style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable private fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Card(modifier.border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = .11f), shape), shape = shape, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = .72f)), content = content)
}

@Composable private fun SummaryCard(label: String, amount: Double, color: Color, modifier: Modifier) {
    val colors = when (label) { "Spent" -> listOf(Color(0xFF633C68), Color(0xFF934A58)); "Invested" -> listOf(Color(0xFF135968), Color(0xFF168177)); else -> listOf(Color(0xFF354E88), Color(0xFF5277A3)) }
    val shape = RoundedCornerShape(22.dp)
    Column(modifier.background(Brush.linearGradient(colors), shape).border(1.dp, Color.White.copy(alpha = .30f), shape).padding(18.dp)) { Text(label.uppercase(), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = .82f)); Spacer(Modifier.height(10.dp)); Text(Inr.format(amount), style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("View details  ›", color = Color.White.copy(alpha = .85f), style = MaterialTheme.typography.labelSmall) }
}

@Composable private fun CategoryRow(category: String, amount: Double, total: Double) { Column { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(category); Text(Inr.format(amount), fontWeight = FontWeight.SemiBold) }; LinearProgressIndicator(progress = { (amount / max(total, 1.0)).toFloat() }, Modifier.fillMaxWidth().padding(top = 5.dp), color = green, trackColor = mint) } }

@Composable private fun EntryList(entries: List<Entry>, onEdit: (Entry) -> Unit, onDelete: (Entry) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("All") }
    val visible = entries.filter { (filter == "All" || it.type.name.equals(filter, true) || filter == "Other" && it.category == "Other") && (query.isBlank() || "${it.category} ${it.note} ${it.source} ${it.account}".contains(query, true)) }.sortedByDescending { it.date }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(top = 16.dp, bottom = 96.dp)) {
        item { Text("Transactions", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
        item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search category or note") }, singleLine = true) }
        item { androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { items(listOf("All", "Expense", "Income", "Investment", "Transfer", "Other")) { f -> FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f) }) } } }
        item { Text("${visible.size} entries · Tap an entry to edit", style = MaterialTheme.typography.bodySmall) }
        if (visible.isEmpty()) item { EmptyState("No matching entries", "Add an entry or change your search.") }
        items(visible, key = { it.id }) { entry -> GlassCard(Modifier.fillMaxWidth().clickable { onEdit(entry) }) { Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(entry.category, fontWeight = FontWeight.SemiBold); Text("${dateOf(entry.date).format(DateTimeFormatter.ofPattern("dd MMM yyyy"))} · ${entry.account.ifBlank { "Unassigned" }}", style = MaterialTheme.typography.bodySmall); if (entry.note.isNotBlank()) Text(entry.note, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }; Column(horizontalAlignment = Alignment.End) { Text(Inr.format(entry.amount), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface); Text(entry.type.name.lowercase().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelSmall); Row { TextButton(onClick = { onEdit(entry) }) { Text("Edit") }; TextButton(onClick = { onDelete(entry) }) { Text("Delete") } } } } } }
    }
}

@Composable private fun Insights(entries: List<Entry>, onDetail: (String, List<Entry>) -> Unit) {
    val expenses = entries.filter { it.type == EntryType.EXPENSE }
    val groups = expenses.groupBy { it.category }.mapValues { it.value.sumOf { e -> e.amount } }.toList().sortedByDescending { it.second }
    val now = LocalDate.now(); val monthly = (5 downTo 0).map { offset -> now.minusMonths(offset.toLong()).withDayOfMonth(1).let { date -> date to expenses.filter { e -> dateOf(e.date).year == date.year && dateOf(e.date).month == date.month }.sumOf { e -> e.amount } } }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(top = 16.dp, bottom = 96.dp)) {
        item { Text("Insights", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
        if (expenses.isEmpty()) item { EmptyState("Charts will appear here", "Add expenses first, then compare monthly spending and categories.") }
        else { item { Text("Expense mix · all time", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text("Tap a slice or category to see transactions", style = MaterialTheme.typography.bodySmall); PieChart(groups) { category -> onDetail("$category · all time", expenses.filter { it.category == category }) }; Legend(groups) { category -> onDetail("$category · all time", expenses.filter { it.category == category }) } }; item { Text("Six-month spending", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text("Tap a month to see its expenses", style = MaterialTheme.typography.bodySmall); SpendingBars(monthly) { date -> onDetail("Spending · ${date.format(DateTimeFormatter.ofPattern("MMM yyyy"))}", expenses.filter { dateOf(it.date).year == date.year && dateOf(it.date).month == date.month }) } } }
    }
}

@Composable private fun PieChart(data: List<Pair<String, Double>>, onSelect: (String) -> Unit) { val colors = listOf(green, Color(0xFF2F80ED), Color(0xFFF2994A), Color(0xFF9B51E0), Color(0xFFEB5757), Color(0xFF56CC9D)); val total = data.sumOf { it.second }; val hole = MaterialTheme.colorScheme.background; Canvas(Modifier.fillMaxWidth().height(220.dp).padding(18.dp).pointerInput(data) { detectTapGestures { point -> val dx = point.x - size.width / 2f; val dy = point.y - size.height / 2f; val radius = minOf(size.width, size.height) / 2f; val distance = kotlin.math.sqrt(dx * dx + dy * dy); if (distance in (radius * .46f)..radius) { val angle = (Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())) + 450.0) % 360.0; var boundary = 0.0; data.firstOrNull { (_, value) -> boundary += value / total * 360; angle < boundary }?.let { onSelect(it.first) } } } }) { val diameter = size.minDimension; val topLeft = androidx.compose.ui.geometry.Offset((size.width - diameter) / 2, (size.height - diameter) / 2); var start = -90f; data.forEachIndexed { i, (_, value) -> val sweep = (value / total * 360).toFloat(); drawArc(colors[i % colors.size], start, sweep, true, topLeft = topLeft, size = androidx.compose.ui.geometry.Size(diameter, diameter)); start += sweep }; drawCircle(hole, diameter * .23f) } }

@Composable private fun Legend(data: List<Pair<String, Double>>, onSelect: (String) -> Unit) { val colors = listOf(green, Color(0xFF2F80ED), Color(0xFFF2994A), Color(0xFF9B51E0), Color(0xFFEB5757), Color(0xFF56CC9D)); Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { data.forEachIndexed { i, item -> Row(Modifier.fillMaxWidth().clickable { onSelect(item.first) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(10.dp).background(colors[i % colors.size], RoundedCornerShape(10.dp))); Spacer(Modifier.width(8.dp)); Text(item.first, Modifier.weight(1f)); Text("${Inr.format(item.second)}  ›") } } } }

@Composable private fun SpendingBars(data: List<Pair<LocalDate, Double>>, onSelect: (LocalDate) -> Unit) { val peak = max(data.maxOfOrNull { it.second } ?: 1.0, 1.0); Row(Modifier.fillMaxWidth().height(190.dp).padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Bottom) { data.forEach { (month, amount) -> Column(Modifier.fillMaxHeight().weight(1f).clickable { onSelect(month) }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) { Text(if (amount > 0) "${(amount / 1000).toInt()}k" else "₹0", style = MaterialTheme.typography.labelSmall); Box(Modifier.fillMaxWidth(.55f).height((amount / peak * 125).dp).background(green, RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))); Spacer(Modifier.height(5.dp)); Text(month.format(DateTimeFormatter.ofPattern("MMM")), style = MaterialTheme.typography.labelSmall) } } } }

@Composable private fun EmptyState(title: String, detail: String) = GlassCard { Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) { Text(title, fontWeight = FontWeight.SemiBold); Spacer(Modifier.height(6.dp)); Text(detail, style = MaterialTheme.typography.bodySmall) } }

@Composable private fun AddEntryDialog(initial: Entry?, existingCategories: List<String>, onDismiss: () -> Unit, onSave: (Entry) -> Unit) {
    var amount by remember(initial) { mutableStateOf(initial?.amount?.toString() ?: "") }
    var category by remember(initial) { mutableStateOf(initial?.category ?: "") }
    var note by remember(initial) { mutableStateOf(initial?.note ?: "") }
    var account by remember(initial) { mutableStateOf(initial?.account ?: "") }
    var type by remember(initial) { mutableStateOf(initial?.type ?: EntryType.EXPENSE) }
    var date by remember(initial) { mutableStateOf(dateOf(initial?.date ?: System.currentTimeMillis()).toString()) }
    var expanded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val choices = ((when (type) { EntryType.INVESTMENT -> investmentCategories; EntryType.INCOME -> incomeCategories; EntryType.TRANSFER -> listOf("Bank transfer", "Credit card payment", "Other transfer"); else -> categories }) + existingCategories).distinct().sorted()
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (initial == null) "Add transaction" else "Edit transaction") }, text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { items(EntryType.entries.toList()) { t -> FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.name.lowercase().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelSmall) }) } }
        OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("Amount (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
        ExposedDropdownMenuBox(expanded, { expanded = !expanded }) { OutlinedTextField(category, { category = it }, Modifier.fillMaxWidth().menuAnchor(), label = { Text("Category — type or select") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) }, singleLine = true); ExposedDropdownMenu(expanded, { expanded = false }) { choices.forEach { item -> DropdownMenuItem({ Text(item) }, { category = item; expanded = false }) } } }
        OutlinedTextField(date, { date = it }, Modifier.fillMaxWidth(), label = { Text("Date (YYYY-MM-DD)") }, singleLine = true)
        OutlinedTextField(account, { account = it }, Modifier.fillMaxWidth(), label = { Text("Bank or card name (optional)") }, supportingText = { Text("For example: Kotak account •5996") }, singleLine = true)
        OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Note or merchant") }, minLines = 2)
        if (initial?.source == "SMS import") Text("Imported from SMS. Changes stay linked to the original message.", style = MaterialTheme.typography.bodySmall)
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    } }, confirmButton = { TextButton(onClick = {
        val value = amount.replace(",", "").toDoubleOrNull(); val parsedDate = runCatching { LocalDate.parse(date.trim()) }.getOrNull()
        error = when { value == null || !value.isFinite() || value <= 0 -> "Enter a valid amount greater than zero."; category.isBlank() -> "Enter a category."; parsedDate == null -> "Enter a valid date in YYYY-MM-DD format."; else -> "" }
        if (error.isEmpty() && value != null && parsedDate != null) onSave(Entry(initial?.id ?: "manual-${java.util.UUID.randomUUID()}", value, category.trim(), note.trim(), parsedDate.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(), type, initial?.source ?: "Manual", account.trim()))
    }) { Text("Save") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

private fun dateOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

private fun accountFromSms(body: String): String {
    val match = Regex("(?i)\\b(credit card|debit card|card|a/c|acct|account)\\s*(?:no\\.?|number|ending|ending in|:)?\\s*([xX*#•-]*[0-9]{3,6})\\b").find(body) ?: return ""
    val kind = when (match.groupValues[1].lowercase()) { "credit card" -> "Credit card"; "debit card" -> "Debit card"; "card" -> "Card"; else -> "Account" }
    return "$kind •${match.groupValues[2].takeLast(4)}"
}

private object SmsImporter {
    data class Result(val entries: List<Entry>)
    fun importLastYear(context: Context, existingIds: Set<String>): Result {
        val cutoff = System.currentTimeMillis() - 365L * 24 * 60 * 60 * 1000
        val list = mutableListOf<Entry>()
        val projection = arrayOf(Telephony.Sms._ID, Telephony.Sms.DATE, Telephony.Sms.BODY)
        context.contentResolver.query(Uri.parse("content://sms/inbox"), projection, "date >= ?", arrayOf(cutoff.toString()), "date DESC")?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(Telephony.Sms._ID); val dateIndex = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE); val bodyIndex = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
            while (cursor.moveToNext()) { val smsId = "sms-${cursor.getString(idIndex)}"; val body = cursor.getString(bodyIndex) ?: ""; val amount = SmsRules.debitAmount(body, smsId, existingIds); if (amount != null) list += Entry(smsId, amount, detectCategory(body), body.take(120), cursor.getLong(dateIndex), EntryType.EXPENSE, "SMS import", accountFromSms(body)) }
        }
        return Result(list)
    }
    private fun detectCategory(text: String): String { val t = text.lowercase(); return when { listOf("swiggy", "zomato", "restaurant", "cafe").any(t::contains) -> "Food & dining"; listOf("uber", "ola", "metro", "irctc", "rapido").any(t::contains) -> "Transport"; listOf("fuel", "petrol", "diesel", "hpcl", "iocl").any(t::contains) -> "Fuel"; listOf("amazon", "flipkart", "myntra").any(t::contains) -> "Shopping"; listOf("electricity", "broadband", "mobile", "recharge", "jio", "airtel").any(t::contains) -> "Bills & recharge"; listOf("hospital", "pharmacy", "medical", "apollo").any(t::contains) -> "Health"; listOf("atm", "cash withdrawal").any(t::contains) -> "Cash withdrawal"; else -> "Other" } }
}

internal object SmsRules {
    private val amount = Regex("(?:Rs\\.?|INR|₹)\\s*([0-9,]+(?:\\.[0-9]{1,2})?)", RegexOption.IGNORE_CASE)
    private val debit = Regex("\\b(debited|spent|paid|payment|purchase|withdrawn|sent)\\b", RegexOption.IGNORE_CASE)
    private val uncertain = Regex("mandate|scheduled|will be debited|will be charged|request|otp|one.time password", RegexOption.IGNORE_CASE)
    fun debitAmount(body: String, id: String, known: Set<String>): Double? {
        if (id in known || uncertain.containsMatchIn(body) || !debit.containsMatchIn(body)) return null
        val value = amount.find(body)?.groupValues?.getOrNull(1)?.replace(",", "")?.toDoubleOrNull() ?: return null
        return value.takeIf { it.isFinite() && it > 0 }
    }
}
