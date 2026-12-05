package com.huhst.jiaowu.ui.screens.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.huhst.jiaowu.data.model.CourseSession
import com.huhst.jiaowu.data.repo.currentWeekOf
import com.huhst.jiaowu.data.repo.isSameDay
import com.huhst.jiaowu.data.repo.weekDayDates
import com.huhst.jiaowu.ui.theme.rememberCourseColors
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import com.huhst.jiaowu.ui.components.EmptyState
import com.huhst.jiaowu.ui.components.LoadingPane
import com.huhst.jiaowu.ui.nav.Routes
import com.huhst.jiaowu.ui.vm.AppViewModel
import com.huhst.jiaowu.ui.vm.SyncUi

private val PeriodColumnWidth = 42.dp
private val HeaderHeight = 46.dp
private val PeriodHeight = 60.dp
private val MondayFirstLabels = listOf("一", "二", "三", "四", "五", "六", "日")
private val SundayFirstLabels = listOf("日", "一", "二", "三", "四", "五", "六")
private val WeekdayLabels = listOf("一", "二", "三", "四", "五", "六", "日")

/** 左右滑动切换周次的最小位移（再小多半是误触）。 */
private val SwipeThreshold = 64.dp

/**
 * 星期几（1=周一 … 7=周日）落在第几列。
 * 周日开头时周日排在最左，周一开头时周一位于最左。
 */
private fun columnIndexOf(weekday: Int, startsSunday: Boolean): Int =
    if (startsSunday) {
        if (weekday == 7) 0 else weekday.coerceIn(1, 6)
    } else {
        (weekday - 1).coerceIn(0, 6)
    }

/** 第几列对应的星期几，[columnIndexOf] 的反函数。 */
private fun weekdayOfColumn(index: Int, startsSunday: Boolean): Int =
    if (startsSunday) {
        if (index == 0) 7 else index.coerceIn(1, 6)
    } else {
        (index + 1).coerceIn(1, 7)
    }

/** 今天星期几（1=周一 … 7=周日）。 */
private fun todayWeekday(): Int {
    val day = Calendar.getInstance().apply { time = Date() }.get(Calendar.DAY_OF_WEEK)
    return if (day == Calendar.SUNDAY) 7 else day - 1
}

/**
 * 课程表：按周查看，支持跨节次的连堂课。
 *
 * 交互：
 *  - 头部左右箭头 / 在课表上左右滑动：切换上一周、下一周；
 *  - 长按空白格子：在这节课的位置手动添加课程；
 *  - 长按自己添加的课程：修改或删除。
 */
@Composable
fun ScheduleScreen(vm: AppViewModel, navController: NavController) {
    val data by vm.data.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val startsSunday = settings.weekStartsSunday

    // 同步来的课表 + 用户手动添加的课程，两者一起展示
    val allSessions = remember(data.sessions, data.customSessions) {
        data.sessions + data.customSessions
    }
    val customIds = remember(data.customSessions) { data.customSessions.map { it.id }.toSet() }

    val maxWeek = remember(allSessions) {
        (allSessions.flatMap { it.weeks }.maxOrNull() ?: 20).coerceIn(1, 30)
    }
    val firstUsedWeek = remember(allSessions) {
        allSessions.flatMap { it.weeks }.minOrNull() ?: 1
    }
    val maxPeriod = remember(allSessions) {
        (allSessions.maxOfOrNull { it.endPeriod } ?: 10).coerceIn(1, 14)
    }

    // 当前周由教学周历推算（第 1 周的周一日期 + 今天），会随日期自行推进。
    // 推算不出来（还没同步过周历）时才退回「第一门课所在的周」。
    val todayWeek = remember(data.weekCalendar, data.lastSyncAt, startsSunday) {
        currentWeekOf(data.weekCalendar, startsSunday)
    }
    val defaultWeek = if (todayWeek > 0) todayWeek.coerceIn(1, maxWeek) else firstUsedWeek

    var week by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(defaultWeek, allSessions.size) {
        if (week == 0 && allSessions.isNotEmpty()) week = defaultWeek
    }
    val displayWeek = if (week == 0) defaultWeek else week
    val isCurrentWeek = todayWeek > 0 && displayWeek == todayWeek

    val weekSessions = remember(allSessions, displayWeek) {
        allSessions.filter { it.weeks.isEmpty() || displayWeek in it.weeks }
    }

    // 这一周 7 天的具体日期 + 今天在第几列（用于表头显示几号、并高亮今天）
    val weekDates = remember(data.weekCalendar, displayWeek, startsSunday) {
        weekDayDates(data.weekCalendar, displayWeek, startsSunday)
    }
    val today = remember { Date() }
    val todayIndex = remember(weekDates, data.lastSyncAt) {
        weekDates.indexOfFirst { isSameDay(it, today) }
    }

    // 不同课程不同颜色，方便一眼分辨
    val courseColors = rememberCourseColors(allSessions.map { it.name })

    // 正在编辑的课程草稿；null 表示对话框没打开
    var draft by remember { mutableStateOf<CourseDraft?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "课程表",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = data.terms.firstOrNull { it.id == data.currentTermId }?.name
                        ?: "尚未获取学期信息",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(
                onClick = { vm.syncNow() },
                enabled = sync !is SyncUi.Running,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "从教务系统同步",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }

        // 周次切换
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            IconButton(
                onClick = { week = (displayWeek - 1).coerceAtLeast(1) },
                enabled = displayWeek > 1,
            ) {
                Icon(Icons.Rounded.KeyboardArrowLeft, contentDescription = "上一周")
            }
            Row(
                modifier = Modifier
                    .width(150.dp)
                    .clickable(enabled = todayWeek > 0) { week = todayWeek },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "第 $displayWeek 周",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (isCurrentWeek) {
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            text = "本周",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            IconButton(
                onClick = { week = (displayWeek + 1).coerceAtMost(maxWeek) },
                enabled = displayWeek < maxWeek,
            ) {
                Icon(Icons.Rounded.KeyboardArrowRight, contentDescription = "下一周")
            }
        }

        when {
            sync is SyncUi.Running && allSessions.isEmpty() -> {
                LoadingPane(label = "正在从教务系统读取…")
            }

            allSessions.isEmpty() -> {
                EmptyState(
                    icon = Icons.Rounded.DateRange,
                    title = "暂无课表",
                    description = "点右上角刷新从教务系统同步；没有教务数据时，也可以自己添加课程。",
                    actionLabel = "手动添加课程",
                    onAction = {
                        val weekday = todayWeekday()
                        draft = CourseDraft(weekday = weekday, startPeriod = 1, endPeriod = 2)
                    },
                )
            }

            else -> {
                Text(
                    text = "左右滑动切换周次 · 长按空白格添加课程",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 2.dp),
                    textAlign = TextAlign.Center,
                )
                ScheduleGrid(
                    sessions = weekSessions,
                    maxPeriod = maxPeriod,
                    weekDates = weekDates,
                    todayIndex = todayIndex,
                    startsSunday = startsSunday,
                    courseColors = courseColors,
                    customIds = customIds,
                    onCourseClick = { session ->
                        navController.navigate(Routes.courseDetail(session.id))
                    },
                    onCustomLongPress = { session -> draft = CourseDraft.from(session) },
                    onBlankLongPress = { weekday, period ->
                        draft = CourseDraft(
                            weekday = weekday,
                            startPeriod = period,
                            endPeriod = period,
                        )
                    },
                    onWeekSwipe = { delta ->
                        val next = (displayWeek + delta).coerceIn(1, maxWeek)
                        if (next != displayWeek) week = next
                    },
                )
            }
        }
    }

    draft?.let { current ->
        CourseEditDialog(
            draft = current,
            maxWeek = maxWeek,
            onDismiss = { draft = null },
            onSave = { session ->
                vm.saveCustomCourse(session)
                draft = null
            },
            onDelete = { id ->
                vm.deleteCustomCourse(id)
                draft = null
            },
        )
    }
}

/** 手动添加的课程在编辑时用的草稿（界面状态，不落盘）。 */
private data class CourseDraft(
    val id: String = "",
    val name: String = "",
    val weekday: Int = 1,
    val startPeriod: Int = 1,
    val endPeriod: Int = 1,
    val weeks: List<Int> = emptyList(),
    val classroom: String = "",
    val teacher: String = "",
) {
    val isNew: Boolean get() = id.isBlank()

    companion object {
        fun from(session: CourseSession) = CourseDraft(
            id = session.id,
            name = session.name,
            weekday = session.weekday,
            startPeriod = session.startPeriod,
            endPeriod = session.endPeriod,
            weeks = session.weeks,
            classroom = session.classroom,
            teacher = session.teacher,
        )
    }
}

@Composable
private fun ScheduleGrid(
    sessions: List<CourseSession>,
    maxPeriod: Int,
    weekDates: List<Date>,
    todayIndex: Int,
    startsSunday: Boolean,
    courseColors: Map<String, Pair<Color, Color>>,
    customIds: Set<String>,
    onCourseClick: (CourseSession) -> Unit,
    onCustomLongPress: (CourseSession) -> Unit,
    onBlankLongPress: (weekday: Int, period: Int) -> Unit,
    onWeekSwipe: (delta: Int) -> Unit,
) {
    val density = LocalDensity.current
    var swipeAccum by remember { mutableFloatStateOf(0f) }

    // pointerInput 的块只在组合时捕获一次闭包，手势回调里读 displayWeek 会拿到旧值；
    // 用 rememberUpdatedState 让回调始终读到最新状态（否则滑动只生效一次）。
    val currentOnWeekSwipe by rememberUpdatedState(onWeekSwipe)
    val currentOnBlankLongPress by rememberUpdatedState(onBlankLongPress)
    val currentOnCustomLongPress by rememberUpdatedState(onCustomLongPress)
    val currentOnCourseClick by rememberUpdatedState(onCourseClick)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .pointerInput(density) {
                val threshold = with(density) { SwipeThreshold.toPx() }
                detectHorizontalDragGestures(
                    onDragStart = { swipeAccum = 0f },
                    onDragCancel = { swipeAccum = 0f },
                    onDragEnd = {
                        if (abs(swipeAccum) > threshold) {
                            // 往左滑（负位移）= 看下一周
                            currentOnWeekSwipe(if (swipeAccum < 0) 1 else -1)
                        }
                        swipeAccum = 0f
                    },
                    onHorizontalDrag = { _, dragAmount -> swipeAccum += dragAmount },
                )
            }
            .padding(horizontal = 8.dp),
    ) {
        val dayWidth: Dp = (maxWidth - PeriodColumnWidth) / 7

        val monthLabel = remember(weekDates) {
            weekDates.firstOrNull()
                ?.let { SimpleDateFormat("M月", Locale.CHINA).format(it) }
                .orEmpty()
        }
        val dayOfMonth = remember(weekDates) {
            weekDates.map { SimpleDateFormat("d", Locale.CHINA).format(it) }
        }
        val highlight = MaterialTheme.colorScheme.primary
        val onHighlight = MaterialTheme.colorScheme.onPrimary
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        val weekdayLabels = if (startsSunday) SundayFirstLabels else MondayFirstLabels

        Column {
            // 表头：左上角写这一周所在的月份，星期下面写具体几号；
            // 「今天」整格换成实心底色（比只改文字颜色明显得多）。
            Row(Modifier.height(HeaderHeight)) {
                Box(
                    modifier = Modifier
                        .width(PeriodColumnWidth)
                        .fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    if (monthLabel.isNotEmpty()) {
                        Text(
                            text = monthLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = muted,
                        )
                    }
                }
                weekdayLabels.forEachIndexed { index, label ->
                    val isToday = index == todayIndex
                    Column(
                        modifier = Modifier
                            .width(dayWidth)
                            .fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Column(
                            modifier = Modifier
                                .background(
                                    color = if (isToday) highlight else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp),
                                )
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isToday) onHighlight else muted,
                                fontWeight = if (isToday) FontWeight.SemiBold else null,
                            )
                            if (dayOfMonth.size == 7) {
                                Text(
                                    text = dayOfMonth[index],
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isToday) onHighlight else muted,
                                    fontWeight = if (isToday) FontWeight.SemiBold else null,
                                )
                            }
                        }
                    }
                }
            }

            // 节次行（作为网格背景）
            for (period in 1..maxPeriod) {
                Row(
                    modifier = Modifier.height(PeriodHeight),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier = Modifier
                            .width(PeriodColumnWidth)
                            .height(PeriodHeight),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Text(
                            text = period.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    for (day in 1..7) {
                        val weekday = weekdayOfColumn(day - 1, startsSunday)
                        // 被课程块挡住的格子不要响应长按，否则会隔着课程弹出「添加课程」
                        val covered = sessions.any {
                            columnIndexOf(it.weekday, startsSunday) == day - 1 &&
                                period in it.startPeriod..it.endPeriod
                        }
                        Box(
                            modifier = Modifier
                                .width(dayWidth)
                                .height(PeriodHeight)
                                .padding(1.dp)
                                .background(
                                    // 所有格子一律同色。
                                    // 「今天」的变化只留在表头那一格；
                                    // 整列加深会把课表压得发闷，也让课程块的颜色变浑。
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = RoundedCornerShape(6.dp),
                                )
                                .then(
                                    if (covered) {
                                        Modifier
                                    } else {
                                        Modifier.pointerInput(weekday, period) {
                                            detectTapGestures(
                                                onLongPress = { currentOnBlankLongPress(weekday, period) },
                                            )
                                        }
                                    },
                                ),
                        )
                    }
                }
            }
        }

        // 课程块（叠在网格之上，跨节次的课按高度拉伸）
        sessions.forEach { session ->
            val dayIndex = columnIndexOf(session.weekday, startsSunday)
            val span = (session.endPeriod - session.startPeriod + 1).coerceAtLeast(1)
            // 按课程名取色：同一门课永远同一个颜色
            val (container, onContainer) = courseColors[session.name]
                ?: (MaterialTheme.colorScheme.primaryContainer to
                    MaterialTheme.colorScheme.onPrimaryContainer)
            val isCustom = session.id in customIds

            Box(
                modifier = Modifier
                    .offset(
                        x = PeriodColumnWidth + dayWidth * dayIndex,
                        y = HeaderHeight + PeriodHeight * (session.startPeriod - 1),
                    )
                    .width(dayWidth)
                    .height(PeriodHeight * span)
                    .padding(1.dp)
                    .background(
                        color = container,
                        shape = RoundedCornerShape(8.dp),
                    )
                    .pointerInput(session.id) {
                        detectTapGestures(
                            onTap = { currentOnCourseClick(session) },
                            onLongPress = {
                                if (isCustom) currentOnCustomLongPress(session)
                            },
                        )
                    }
                    .padding(4.dp),
            ) {
                Text(
                    text = buildString {
                        append(session.name)
                        if (session.classroom.isNotBlank()) {
                            append('\n')
                            append(session.classroom)
                        }
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
                    color = onContainer,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

/** 添加 / 编辑课程的对话框。地点、教师是选填。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CourseEditDialog(
    draft: CourseDraft,
    maxWeek: Int,
    onDismiss: () -> Unit,
    onSave: (CourseSession) -> Unit,
    onDelete: (String) -> Unit,
) {
    var name by remember(draft) { mutableStateOf(draft.name) }
    var weekday by remember(draft) { mutableIntStateOf(draft.weekday.coerceIn(1, 7)) }
    var startText by remember(draft) { mutableStateOf(draft.startPeriod.toString()) }
    var endText by remember(draft) { mutableStateOf(draft.endPeriod.toString()) }
    var weeksText by remember(draft) { mutableStateOf(formatWeeks(draft.weeks)) }
    var classroom by remember(draft) { mutableStateOf(draft.classroom) }
    var teacher by remember(draft) { mutableStateOf(draft.teacher) }
    var nameError by remember { mutableStateOf(false) }
    var weeksError by remember { mutableStateOf(false) }

    val start = startText.toIntOrNull()
    val end = endText.toIntOrNull()
    val periodError = start == null || end == null || start < 1 || end < start

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (draft.isNew) "添加课程" else "编辑课程") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        nameError = false
                    },
                    label = { Text("课程名称") },
                    singleLine = true,
                    isError = nameError,
                    supportingText = if (nameError) {
                        { Text("请填写课程名称") }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(12.dp))
                Text(
                    text = "星期",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // 七个星期用 FlowRow 折行而不是横向滚动：
                // 滚动的话右边几个会被裁掉，用户根本不知道还能往右拖。
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    WeekdayLabels.forEachIndexed { index, label ->
                        val value = index + 1
                        FilterChip(
                            selected = weekday == value,
                            onClick = { weekday = value },
                            label = { Text("周$label") },
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = startText,
                        onValueChange = { startText = it.filter(Char::isDigit).take(2) },
                        label = { Text("开始节") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "至",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                    OutlinedTextField(
                        value = endText,
                        onValueChange = { endText = it.filter(Char::isDigit).take(2) },
                        label = { Text("结束节") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (periodError) {
                    Text(
                        text = "节次需为数字，且结束节不小于开始节",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }

                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = weeksText,
                    onValueChange = {
                        weeksText = it
                        weeksError = false
                    },
                    label = { Text("周次") },
                    placeholder = { Text("如 1-$maxWeek；留空表示每周") },
                    singleLine = true,
                    isError = weeksError,
                    supportingText = if (weeksError) {
                        { Text("格式不对，试试 1-16 或 1,3,5-8") }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = classroom,
                    onValueChange = { classroom = it },
                    label = { Text("上课地点（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = teacher,
                    onValueChange = { teacher = it },
                    label = { Text("上课教师（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val weeks = parseWeeks(weeksText)
                    when {
                        name.isBlank() -> nameError = true
                        periodError -> Unit
                        weeks == null -> weeksError = true
                        else -> onSave(
                            CourseSession(
                                id = draft.id.ifBlank { "custom-${UUID.randomUUID()}" },
                                name = name.trim(),
                                teacher = teacher.trim(),
                                classroom = classroom.trim(),
                                weekday = weekday,
                                startPeriod = start!!,
                                endPeriod = end!!,
                                weeks = weeks,
                                courseType = "自定义",
                            ),
                        )
                    }
                },
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            Row {
                if (!draft.isNew) {
                    TextButton(onClick = { onDelete(draft.id) }) {
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    )
}

/**
 * 把「1-16, 18」这类文本解析成周次列表。
 *
 * 返回空列表表示「每周都上」（课表过滤逻辑里空 weeks 就是这个含义）；
 * 返回 null 表示格式不合法。支持中英文逗号、顿号、空格，以及全角/长横线。
 */
private fun parseWeeks(raw: String): List<Int>? {
    val text = raw.trim()
    if (text.isEmpty()) return emptyList()

    val result = sortedSetOf<Int>()
    for (part in text.split(',', '，', '、', ' ')) {
        val token = part.trim()
        if (token.isEmpty()) continue
        val normalized = token.replace('－', '-').replace('—', '-').replace('~', '-')
        if ('-' in normalized) {
            val pieces = normalized.split('-').filter { it.isNotBlank() }
            if (pieces.size != 2) return null
            val from = pieces[0].trim().toIntOrNull() ?: return null
            val to = pieces[1].trim().toIntOrNull() ?: return null
            if (from < 1 || to < from || to > 30) return null
            for (week in from..to) result += week
        } else {
            val week = normalized.toIntOrNull() ?: return null
            if (week < 1 || week > 30) return null
            result += week
        }
    }
    return result.ifEmpty { null }?.toList()
}

/** 周次列表 → 「1-16,18」这样的文本，用于编辑时回填。 */
private fun formatWeeks(weeks: List<Int>): String {
    if (weeks.isEmpty()) return ""
    val sorted = weeks.distinct().sorted()
    val parts = mutableListOf<String>()
    var i = 0
    while (i < sorted.size) {
        var j = i
        while (j + 1 < sorted.size && sorted[j + 1] == sorted[j] + 1) j++
        parts += if (j - i >= 2) {
            "${sorted[i]}-${sorted[j]}"
        } else {
            (i..j).joinToString(",") { sorted[it].toString() }
        }
        i = j + 1
    }
    return parts.joinToString(",")
}
