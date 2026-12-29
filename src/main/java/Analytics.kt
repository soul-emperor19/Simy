package app.simy.study

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private fun formatMinutes(mins: Int): String = when {
    mins <= 0 -> "0m"
    mins < 60 -> "${mins}m"
    mins % 60 == 0 -> "${mins / 60}h"
    else -> "${mins / 60}h ${mins % 60}m"
}

@Composable
fun ColumnScope.ProgressAnalytics(m: Study) {
    val hue = purple
    val tint = lavender
    val peach = Color(0xffe4bea0)
    val today = m.today

    val rows = m.items
    val tasks = remember(rows) { rows.filter { !it.has("answer") } }
    val doneTasks = tasks.count { it.optBoolean("done") }
    val taskRatio = if (tasks.isEmpty()) 0f else doneTasks.toFloat() / tasks.size
    val flashcards = rows.size - tasks.size

    // Monday -> Sunday for the current week
    val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val weekDays = remember(today, m.studied, m.total) {
        (0..6).map { offset ->
            val d = weekStart.plusDays(offset.toLong())
            val mins = if (d == today) m.studied else m.prefs.getInt("day:$d", 0)
            d to mins
        }
    }
    val weekTotalMins = weekDays.sumOf { it.second }

    val goal = m.goalMinutes
    val todayProgress = ((m.studied+m.todaySeconds/60f) / goal).coerceIn(0f, 1f)
    val arc by animateFloatAsState(todayProgress, tween(750), label = "TodayArc")
    val taskAnim by animateFloatAsState(taskRatio, tween(650), label = "TaskBar")

    // 1. Hero Overview Card
    Column(
        Modifier
            .fillMaxWidth()
            .glass()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(Modifier.size(116.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 10.dp.toPx()
                    val r = (size.minDimension - stroke) / 2
                    drawCircle(Color.White.copy(0.10f), r, style = Stroke(stroke))
                    drawArc(
                        Brush.linearGradient(listOf(lerp(hue, Color.White, 0.55f), hue, tint)),
                        -90f,
                        360f * arc,
                        false,
                        center - Offset(r, r),
                        Size(r * 2, r * 2),
                        style = Stroke(stroke, cap = StrokeCap.Round)
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Label("${(todayProgress * 100).toInt()}%", 24, true)
                    Label("Daily Goal", 11, c = soft.copy(0.85f))
                }
            }

            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(peach.copy(0.16f))
                            .border(1.dp, peach.copy(0.30f), RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        StreakFlame(m.streak,19.dp)
                    }
                    Column {
                        Label("${m.streak} Day${if (m.streak == 1) "" else "s"}", 16, true)
                        Label("Current Streak", 11, c = soft.copy(0.75f))
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(tint.copy(0.16f))
                            .border(1.dp, tint.copy(0.30f), RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Schedule, null, Modifier.size(19.dp), tint = tint)
                    }
                    Column {
                        Label("${studyLabel(m.studied,m.todaySeconds)} / ${formatMinutes(goal)}", 15, true)
                        Label("Studied Today", 11, c = soft.copy(0.75f))
                    }
                }
            }
        }

        // Task completion bar inside hero card
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.CheckCircleOutline, null, Modifier.size(15.dp), tint = tint)
                    Label("Tasks Completed", 12, true, soft)
                }
                Label("$doneTasks of ${tasks.size}", 12, true, tint)
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(0.10f))
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(taskAnim.coerceIn(0f, 1f))
                        .clip(CircleShape)
                        .background(Brush.horizontalGradient(listOf(hue, tint)))
                )
            }
        }
    }

    // 2. Quick Stat Tiles
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(GAP)
    ) {
        Row(
            Modifier
                .weight(1f)
                .liquid { m.page = 2 }
                .glass()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tint.copy(0.16f))
                    .border(1.dp, tint.copy(0.28f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Timer, null, Modifier.size(20.dp), tint = tint)
            }
            Column {
                Label(studyLabel(m.total,m.totalSeconds), 17, true)
                Label("Total Study", 11, c = soft.copy(0.75f))
            }
        }

        Row(
            Modifier
                .weight(1f)
                .liquid { m.page = 4 }
                .glass()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(peach.copy(0.16f))
                    .border(1.dp, peach.copy(0.28f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(20.dp), tint = peach)
            }
            Column {
                Label("$flashcards", 17, true)
                Label("Flashcards", 11, c = soft.copy(0.75f))
            }
        }
    }

    // 3. Full Remaining-Space Vertical Daily Breakdown Card
    Column(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .glass()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Label("Daily Breakdown", 16, true)
                Label("${formatMinutes(weekTotalMins)} this week", 12, c = soft.copy(0.75f))
            }
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(tint.copy(0.14f))
                    .border(1.dp, tint.copy(0.28f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Label("Goal ${formatMinutes(goal)}", 11, true, tint)
            }
        }

        Row(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            weekDays.forEach { (date, mins) ->
                val isToday = date == today
                val pct = (mins.toFloat() / goal).coerceIn(0f, 1f)
                val barAnim by animateFloatAsState(pct, tween(650), label = "VBar$date")
                val dayName = if (isToday) "Today"
                    else date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())

                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Label(
                            "${(pct * 100).toInt()}%",
                            11,
                            true,
                            if (pct > 0f || isToday) tint else soft.copy(0.55f),
                            align = TextAlign.Center
                        )
                        Label(
                            formatMinutes(mins),
                            10,
                            c = if (mins > 0) Color.White else soft.copy(0.55f),
                            align = TextAlign.Center
                        )
                    }

                    Box(
                        Modifier
                            .width(22.dp)
                            .weight(1f)
                            .clip(RoundedCornerShape(11.dp))
                            .background(Color.White.copy(if (isToday) 0.12f else 0.08f))
                            .then(
                                if (isToday) Modifier.border(
                                    1.dp,
                                    tint.copy(0.32f),
                                    RoundedCornerShape(11.dp)
                                ) else Modifier
                            ),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        if (barAnim > 0f) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight(barAnim)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(
                                        if (isToday) Brush.verticalGradient(listOf(tint, hue))
                                        else Brush.verticalGradient(listOf(peach.copy(0.88f), hue.copy(0.75f)))
                                    )
                            )
                        }
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Label(
                            dayName,
                            11,
                            b = isToday,
                            c = if (isToday) tint else Color.White,
                            align = TextAlign.Center
                        )
                        Label(
                            "${date.dayOfMonth}",
                            10,
                            c = soft.copy(0.6f),
                            align = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}
