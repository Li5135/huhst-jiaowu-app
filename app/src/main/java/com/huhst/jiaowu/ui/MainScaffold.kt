package com.huhst.jiaowu.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.huhst.jiaowu.ui.nav.Routes
import com.huhst.jiaowu.ui.nav.TopDestination
import com.huhst.jiaowu.ui.screens.grades.GradesScreen
import com.huhst.jiaowu.ui.screens.more.MoreScreen
import com.huhst.jiaowu.ui.components.AppBackground
import com.huhst.jiaowu.ui.screens.profile.AboutScreen
import com.huhst.jiaowu.ui.screens.profile.PreferencesScreen
import com.huhst.jiaowu.ui.screens.profile.ProfileScreen
import com.huhst.jiaowu.ui.screens.progress.ProgressDetailScreen
import com.huhst.jiaowu.ui.screens.progress.ProgressScreen
import com.huhst.jiaowu.ui.screens.schedule.CourseDetailScreen
import com.huhst.jiaowu.ui.screens.schedule.ScheduleScreen
import com.huhst.jiaowu.ui.vm.AppViewModel
import com.huhst.jiaowu.ui.vm.SyncUi

/**
 * 主界面：底部导航 + 路由。
 *
 * 过渡动效统一走 [tween] 缓动，**不使用弹簧**——
 * 对应 MotionScheme.standard() 的「平滑、不回弹」。
 */
@Composable
fun MainScaffold(vm: AppViewModel) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val syncState by vm.sync.collectAsStateWithLifecycle()

    LaunchedEffect(syncState) {
        when (val s = syncState) {
            is SyncUi.Done -> {
                snackbarHostState.showSnackbar(s.message)
                vm.dismissSyncMessage()
            }

            is SyncUi.Error -> {
                snackbarHostState.showSnackbar(s.message)
                vm.dismissSyncMessage()
            }

            else -> Unit
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val settings by vm.settings.collectAsStateWithLifecycle()

    Scaffold(
        // 容器透明，让自定义背景能透上来；未设置背景时 AppBackground 会铺 surface
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (currentRoute in Routes.topLevel) {
                JiaowuNavigationBar(
                    currentRoute = currentRoute,
                    onSelect = { destination ->
                        navController.navigate(destination.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize()) {
            AppBackground(settings.scheduleBackground)

            NavHost(
                navController = navController,
                startDestination = Routes.SCHEDULE,
                modifier = Modifier.padding(innerPadding),
                // ⚠️ 位移必须是**整屏宽**，不能只挪一点点。
                // 曾经用的是「淡入淡出 + 位移 10%」：两个页面几乎停在同一位置交叉淡化，
                // 而页面为了透出自定义背景是透明的，于是两页文字直接叠加成重影。
                // 整屏位移让新旧两页始终**并排接力**（旧的滑出多少、新的就补进多少），
                // 任一时刻只可能看到一页，同时保留前进/后退的方向感。
                //
                // 方向按**底部导航栏里的先后位置**决定：切到右边的 tab 从右侧进、
                // 切到左边的 tab 从左侧进。不能一律「从右进」——否则从「课程表」
                // 切到它左边的「其他功能」时，看起来是倒着走的。
                // 二级页面没有位置可言，前进一律从右进、后退一律从左进。
                enterTransition = {
                    val dir = tabDirection(
                        initialState.destination.route,
                        targetState.destination.route,
                        fallback = 1,
                    )
                    slideInHorizontally(tween(300)) { it * dir }
                },
                exitTransition = {
                    val dir = tabDirection(
                        initialState.destination.route,
                        targetState.destination.route,
                        fallback = 1,
                    )
                    slideOutHorizontally(tween(300)) { -it * dir }
                },
                popEnterTransition = {
                    val dir = tabDirection(
                        initialState.destination.route,
                        targetState.destination.route,
                        fallback = -1,
                    )
                    slideInHorizontally(tween(300)) { it * dir }
                },
                popExitTransition = {
                    val dir = tabDirection(
                        initialState.destination.route,
                        targetState.destination.route,
                        fallback = -1,
                    )
                    slideOutHorizontally(tween(300)) { -it * dir }
                },
            ) {
            composable(Routes.MORE) { MoreScreen(vm, navController) }
            composable(Routes.SCHEDULE) { ScheduleScreen(vm, navController) }
            composable(Routes.PROFILE) { ProfileScreen(vm, navController) }

            // 「其他功能」下的二级页面
            composable(Routes.GRADES) { GradesScreen(vm, navController) }
            composable(Routes.PROGRESS) { ProgressScreen(vm, navController) }

            composable(Routes.SETTINGS) { PreferencesScreen(vm, navController) }
            composable(Routes.ABOUT) { AboutScreen(vm, navController) }

            composable(
                route = Routes.PROGRESS_DETAIL,
                arguments = listOf(navArgument("courseId") { type = NavType.StringType }),
            ) { entry ->
                ProgressDetailScreen(
                    vm = vm,
                    courseId = entry.arguments?.getString("courseId").orEmpty(),
                    navController = navController,
                )
            }

            composable(
                route = Routes.COURSE_DETAIL,
                arguments = listOf(navArgument("sessionId") { type = NavType.StringType }),
            ) { entry ->
                CourseDetailScreen(
                    vm = vm,
                    sessionId = entry.arguments?.getString("sessionId").orEmpty(),
                    navController = navController,
                )
            }
            }
        }
    }
}

/**
 * 两个路由之间该往哪边滑。
 *
 * 返回值给「新页面从哪一侧进入」用：+1 = 从右侧进，-1 = 从左侧进。
 * 只有两端都是底部导航的 tab 时才有「谁在左边」可言；
 * 其他情况（进出二级页面）交给 [fallback]，保持前进/后退的常规方向。
 */
private fun tabDirection(from: String?, to: String?, fallback: Int): Int {
    val fromIndex = TopDestination.entries.indexOfFirst { it.route == from }
    val toIndex = TopDestination.entries.indexOfFirst { it.route == to }
    return if (fromIndex >= 0 && toIndex >= 0) {
        (toIndex - fromIndex).coerceIn(-1, 1)
    } else {
        fallback
    }
}

@Composable
private fun JiaowuNavigationBar(
    currentRoute: String?,
    onSelect: (TopDestination) -> Unit,
) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        TopDestination.entries.forEach { destination ->
            val selected = currentRoute == destination.route
            NavigationBarItem(
                selected = selected,
                onClick = { if (!selected) onSelect(destination) },
                icon = {
                    Icon(
                        imageVector = destination.icon,
                        contentDescription = destination.label,
                    )
                },
                label = {
                    Text(
                        text = destination.label,
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
                alwaysShowLabel = true,
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}
