package app.simy.study

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private val plannerTabs = listOf("Daily", "Weekly", "Monthly")
private val weekdayLabels = listOf("M", "T", "W", "T", "F", "S", "S")
private val shortDateFmt = DateTimeFormatter.ofPattern("d MMM")
private val dailyTitleFmt = DateTimeFormatter.ofPattern("EEE, d MMM")

private fun JSONObject.taskDate(fallback: LocalDate): LocalDate =
    optString("date").takeIf { it.isNotBlank() }?.let {
        runCatching { LocalDate.parse(it) }.getOrNull()
    } ?: fallback

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnScope.StudyPlanner(m: Study) {
    val today = m.today
    var lastToday by remember { mutableStateOf(today) }
    var selectedDate by remember { mutableStateOf(today) }
    var currentMonth by remember { mutableStateOf(YearMonth.from(today)) }
    var tab by remember { mutableIntStateOf(0) }
    var input by remember { mutableStateOf("") }

    // Auto-advance to the new day at midnight if the user was viewing today.
    LaunchedEffect(today) {
        if (today != lastToday) {
            if (selectedDate == lastToday) {
                selectedDate = today
                currentMonth = YearMonth.from(today)
            }
            lastToday = today
        }
    }

    val rows = m.items
    val allTasks = remember(rows) { rows.filter { !it.has("answer") } }
    val taskDates = remember(allTasks, today) {
        allTasks.map { it.taskDate(today) }.toSet()
    }

    val weekStart = selectedDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val weekEnd = weekStart.plusDays(6)
    val selectedMonth = YearMonth.from(selectedDate)

    val filteredTasks = remember(allTasks, tab, selectedDate, today) {
        allTasks.filter { row ->
            val d = row.taskDate(today)
            val created = row.optString("createdAt").takeIf { it.isNotBlank() }?.let {
                runCatching { LocalDate.parse(it) }.getOrNull()
            } ?: d
            val scope = row.optString("scope", "daily")
            val age = ChronoUnit.DAYS.between(created, selectedDate)
            when (tab) {
                0 -> d == selectedDate
                1 -> {
                    val inRollingWeek = scope == "weekly" && age in 0..6
                    val inCalendarWeek = !d.isBefore(weekStart) && !d.isAfter(weekEnd)
                    inRollingWeek || inCalendarWeek
                }
                else -> {
                    val inRollingMonth = scope == "monthly" && age in 0..29
                    val inCalendarMonth = YearMonth.from(d) == selectedMonth
                    inRollingMonth || inCalendarMonth
                }
            }
        }.sortedBy { it.optBoolean("done") }
    }

    val rangeLabel = when (tab) {
        0 -> if (selectedDate == today) "Today · ${selectedDate.format(shortDateFmt)}"
             else selectedDate.format(dailyTitleFmt)
        1 -> "${weekStart.format(shortDateFmt)} – ${weekEnd.format(shortDateFmt)}"
        else -> "${selectedMonth.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${selectedMonth.year}"
    }

    var editing by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboardOpen = WindowInsets.isImeVisible
    LaunchedEffect(keyboardOpen) {
        if (!keyboardOpen && editing) focus.clearFocus()
    }
    androidx.activity.compose.BackHandler(editing && !keyboardOpen) { focus.clearFocus() }

    AnimatedVisibility(
        visible = !editing && !keyboardOpen,
        enter = expandVertically(expandFrom = Alignment.Top, animationSpec = tween(280)) + fadeIn(tween(200)),
        exit = shrinkVertically(shrinkTowards = Alignment.Top, animationSpec = tween(220)) + fadeOut(tween(140))
    ) {
        CalendarCard(
            month = currentMonth,
            selected = selectedDate,
            today = today,
            markedDates = taskDates,
            goalProgress = { date ->
                val mins = if (date == today) m.studied + m.todaySeconds / 60f
                           else m.prefs.getInt("day:$date", 0).toFloat()
                (mins / m.goalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
            },
            onMonthChange = { currentMonth = it },
            onSelect = {
                selectedDate = it
                currentMonth = YearMonth.from(it)
            }
        )
    }

    // Container 2: Remaining-space Planner Container with 3 sections (Daily / Weekly / Monthly)
    Column(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .glass()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 3-section segmented control
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            plannerTabs.forEachIndexed { i, title ->
                val active = tab == i
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .then(
                            if (active) Modifier
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            lerp(purple, Color.White, 0.28f),
                                            purple.copy(alpha = 0.88f)
                                        )
                                    )
                                )
                                .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                            else Modifier
                        )
                        .clickable { tab = i }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Label(
                        title,
                        13,
                        b = active,
                        c = if (active) Color(0xff141720) else soft,
                        align = TextAlign.Center
                    )
                }
            }
        }

        // Section summary header
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Label("${plannerTabs[tab]} Planner", 16, true)
                Label(rangeLabel, 12, c = soft.copy(alpha = 0.82f))
            }
            val doneCount = filteredTasks.count { it.optBoolean("done") }
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(lavender.copy(alpha = 0.16f))
                    .border(1.dp, lavender.copy(alpha = 0.30f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Label("$doneCount / ${filteredTasks.size}", 12, true, lavender)
            }
        }

        // Scrollable task list filling the remaining container height
        AnimatedContent(
            targetState = Triple(tab, selectedDate, filteredTasks),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "PlannerList"
        ) { (_, _, list) ->
            if (list.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Label("No ${plannerTabs[tab].lowercase()} tasks yet", 14, true, soft)
                        Label("Add a task below to plan ahead", 12, c = soft.copy(alpha = 0.65f))
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(list, key = { it.getString("rowId") }) { row ->
                        val done = row.optBoolean("done")
                        val d = row.taskDate(today)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .then(
                                    if (done) Modifier
                                        .background(
                                            Brush.linearGradient(
                                                listOf(
                                                    lerp(purple, Color.White, 0.18f).copy(alpha = 0.46f),
                                                    purple.copy(alpha = 0.34f)
                                                )
                                            )
                                        )
                                        .border(1.dp, lavender.copy(alpha = 0.52f), RoundedCornerShape(16.dp))
                                    else Modifier
                                        .background(Color.White.copy(alpha = 0.075f))
                                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                                )
                                .clickable {
                                    m.save(m.items.map {
                                        if(it.optString("rowId")==row.optString("rowId"))
                                            JSONObject(it.toString()).put("done", !done) else it
                                    })
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(if (done) lavender else Color.Transparent)
                                    .border(1.5.dp, if (done) lavender else soft.copy(alpha = 0.55f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (done) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        null,
                                        Modifier.size(14.dp),
                                        tint = Color(0xff141720)
                                    )
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    row.optString("text"),
                                    fontSize = 14.sp,
                                    color = Color.White,
                                    textDecoration = TextDecoration.None,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (tab != 0) {
                                    val created = row.optString("createdAt").takeIf { it.isNotBlank() }?.let {
                                        runCatching { LocalDate.parse(it) }.getOrNull()
                                    } ?: d
                                    val scope = row.optString("scope", "daily")
                                    val dayNum = (ChronoUnit.DAYS.between(created, selectedDate) + 1)
                                    val meta = when {
                                        tab == 1 && scope == "weekly" && dayNum in 1..7 ->
                                            "${created.format(shortDateFmt)} · Day $dayNum/7"
                                        tab == 2 && scope == "monthly" && dayNum in 1..30 ->
                                            "${created.format(shortDateFmt)} · Day $dayNum/30"
                                        else -> d.format(dailyTitleFmt)
                                    }
                                    Label(meta, 11, c = lavender.copy(alpha = 0.78f))
                                }
                            }
                            IconButton(
                                onClick = { m.save(m.items.filterNot { it.optString("rowId")==row.optString("rowId") }) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    "Delete",
                                    Modifier.size(18.dp),
                                    tint = soft.copy(alpha = 0.7f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Compact add-task input bar anchored at the bottom of the container
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f).onFocusChanged { editing = it.isFocused },
                singleLine = true,
                placeholder = {
                    Label("Add ${plannerTabs[tab].lowercase()} task...", 13, c = soft.copy(alpha = 0.6f))
                },
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = lavender.copy(alpha = 0.65f),
                    unfocusedBorderColor = Color.White.copy(alpha = 0.16f),
                    focusedContainerColor = Color.White.copy(alpha = 0.06f),
                    unfocusedContainerColor = Color.White.copy(alpha = 0.04f),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = lavender
                )
            )
            val canAdd = input.isNotBlank()
            Box(
                Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (canAdd) Brush.linearGradient(listOf(lerp(purple, Color.White, 0.28f), purple))
                        else Brush.linearGradient(listOf(Color.White.copy(0.08f), Color.White.copy(0.06f)))
                    )
                    .border(
                        1.dp,
                        if (canAdd) Color.White.copy(0.35f) else Color.White.copy(0.12f),
                        RoundedCornerShape(16.dp)
                    )
                    .clickable(enabled = canAdd) {
                        val row = JSONObject()
                            .put("text", input.trim())
                            .put("date", selectedDate.toString())
                            .put("createdAt", selectedDate.toString())
                            .put("scope", plannerTabs[tab].lowercase())
                            .put("done", false)
                        m.save(rows + row)
                        input = ""
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Add,
                    "Add task",
                    tint = if (canAdd) Color(0xff141720) else soft.copy(0.5f)
                )
            }
        }
    }
}

private fun leetGreen(pct: Float): Color? = when {
    pct <= 0f -> null
    pct < 0.25f -> Color(0xff0e4429)
    pct < 0.50f -> Color(0xff006d32)
    pct < 0.80f -> Color(0xff26a641)
    else -> Color(0xff39d353)
}

@Composable
private fun CalendarCard(
    month: YearMonth,
    selected: LocalDate,
    today: LocalDate,
    markedDates: Set<LocalDate>,
    goalProgress: (LocalDate) -> Float,
    onMonthChange: (YearMonth) -> Unit,
    onSelect: (LocalDate) -> Unit
) {
    val firstDay = month.atDay(1)
    val leadingBlanks = (firstDay.dayOfWeek.value - 1) // Monday = 0 .. Sunday = 6
    val daysInMonth = month.lengthOfMonth()
    val totalCells = ((leadingBlanks + daysInMonth + 6) / 7) * 7
    val weeks = totalCells / 7
    val title = "${month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${month.year}"

    Column(
        Modifier
            .fillMaxWidth()
            .glass()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Month Header
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Label(title, 16, true)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(0.08f))
                        .border(1.dp, Color.White.copy(0.14f), CircleShape)
                        .clickable { onMonthChange(month.minusMonths(1)) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.ChevronLeft, "Previous month", Modifier.size(18.dp), tint = Color.White)
                }
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(0.08f))
                        .border(1.dp, Color.White.copy(0.14f), CircleShape)
                        .clickable { onMonthChange(month.plusMonths(1)) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.ChevronRight, "Next month", Modifier.size(18.dp), tint = Color.White)
                }
            }
        }

        // Weekday labels
        Row(Modifier.fillMaxWidth()) {
            weekdayLabels.forEach { day ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Label(day, 11, true, soft.copy(alpha = 0.65f), TextAlign.Center)
                }
            }
        }

        // Calendar grid
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(weeks) { week ->
                Row(Modifier.fillMaxWidth()) {
                    repeat(7) { col ->
                        val cellIndex = week * 7 + col
                        val dayNum = cellIndex - leadingBlanks + 1
                        if (dayNum in 1..daysInMonth) {
                            val date = month.atDay(dayNum)
                            val isSelected = date == selected
                            val isToday = date == today
                            val hasTask = date in markedDates
                            val pct = goalProgress(date)
                            val heatColor = leetGreen(pct)
                            val darkText = (heatColor != null && pct >= 0.50f) || (isSelected && heatColor == null)
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .padding(horizontal = 2.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .then(
                                        when {
                                            heatColor != null -> Modifier
                                                .background(heatColor.copy(alpha = 0.90f))
                                                .border(
                                                    width = if (isSelected) 1.5.dp else 1.dp,
                                                    color = when {
                                                        isSelected -> Color.White
                                                        isToday -> lavender
                                                        else -> Color(0xff39d353).copy(alpha = 0.35f)
                                                    },
                                                    shape = RoundedCornerShape(11.dp)
                                                )
                                            isSelected -> Modifier
                                                .background(
                                                    Brush.linearGradient(
                                                        listOf(lerp(purple, Color.White, 0.28f), purple.copy(0.9f))
                                                    )
                                                )
                                                .border(1.dp, Color.White.copy(0.45f), RoundedCornerShape(11.dp))
                                            isToday -> Modifier
                                                .background(lavender.copy(0.12f))
                                                .border(1.dp, lavender.copy(0.55f), RoundedCornerShape(11.dp))
                                            else -> Modifier
                                        }
                                    )
                                    .clickable { onSelect(date) },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Label(
                                        "$dayNum",
                                        12,
                                        b = isSelected || isToday || heatColor != null,
                                        c = when {
                                            darkText -> Color(0xff0b120e)
                                            heatColor != null -> Color.White
                                            isToday -> lavender
                                            else -> Color.White
                                        },
                                        align = TextAlign.Center
                                    )
                                    if (hasTask) {
                                        Box(
                                            Modifier
                                                .size(4.dp)
                                                .background(
                                                    if (darkText) Color(0xff0b120e) else lavender,
                                                    CircleShape
                                                )
                                        )
                                    }
                                }
                            }
                        } else {
                            Spacer(Modifier.weight(1f).height(34.dp))
                        }
                    }
                }
            }
        }
    }
}
