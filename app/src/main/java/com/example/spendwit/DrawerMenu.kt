package com.example.spendwit

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.spendwit.data.UserProfile
import com.example.spendwit.ui.theme.HeaderEnd
import com.example.spendwit.ui.theme.HeaderStart

// How much of the screen width the drawer covers (0.5 = 50%)
private const val DRAWER_WIDTH_FRACTION = 0.5f

@Composable
fun AppDrawer(
    drawerState: DrawerState,
    current: Screen,
    profile: UserProfile?,
    hasUnreadWhatsNew: Boolean = true,
    hasPendingFamilyRequests: Boolean = false,
    onNavigate: (Screen) -> Unit,
    content: @Composable () -> Unit
) {
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            Surface(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(DRAWER_WIDTH_FRACTION),
                shape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Header with the app name and the user's details
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Brush.horizontalGradient(listOf(HeaderStart, HeaderEnd)))
                            .statusBarsPadding()
                            .padding(16.dp)
                    ) {
                        Text(
                            "SpendWit",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1
                        )
                        if (profile != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                profile.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                profile.email,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Spacer(Modifier.height(8.dp))

                        // Group 1: Main navigation
                        DrawerItem(
                            label = "Home",
                            selected = current == Screen.HOME,
                            onClick = { onNavigate(Screen.HOME) }
                        ) { Icon(Icons.Filled.Home, contentDescription = null) }

                        val isInsightsSelected =
                            current == Screen.INSIGHTS || current == Screen.INSIGHTS_FAMILY
                        var insightsExpanded by rememberSaveable {
                            mutableStateOf(isInsightsSelected)
                        }
                        LaunchedEffect(isInsightsSelected) {
                            if (isInsightsSelected) insightsExpanded = true
                        }

                        DrawerDropdownItem(
                            label = "Insights",
                            selected = isInsightsSelected,
                            expanded = insightsExpanded,
                            onClick = { insightsExpanded = !insightsExpanded }
                        ) { DonutIcon() }

                        SpendWitAnimatedVisibility(visible = insightsExpanded) {
                            Column {
                                DrawerSubItem(
                                    label = "Personal",
                                    selected = current == Screen.INSIGHTS,
                                    onClick = { onNavigate(Screen.INSIGHTS) }
                                ) {
                                    Icon(
                                        Icons.Filled.Person,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                DrawerSubItem(
                                    label = "Family",
                                    selected = current == Screen.INSIGHTS_FAMILY,
                                    onClick = { onNavigate(Screen.INSIGHTS_FAMILY) }
                                ) {
                                    FamilyIcon(modifier = Modifier.size(20.dp))
                                }
                            }
                        }

                        DrawerItem(
                            label = "Budget",
                            selected = current == Screen.BUDGET,
                            onClick = { onNavigate(Screen.BUDGET) }
                        ) { WalletIcon() }

                        DrawerItem(
                            label = "Family",
                            selected = current == Screen.FAMILY,
                            showDot = hasPendingFamilyRequests && current != Screen.FAMILY,
                            onClick = { onNavigate(Screen.FAMILY) }
                        ) { FamilyIcon() }

                        DrawerItem(
                            label = "Profile",
                            selected = current == Screen.PROFILE,
                            onClick = { onNavigate(Screen.PROFILE) }
                        ) { Icon(Icons.Filled.Person, contentDescription = null) }

                        DrawerItem(
                            label = "Settings",
                            selected = current == Screen.SETTINGS,
                            onClick = { onNavigate(Screen.SETTINGS) }
                        ) { Icon(Icons.Filled.Settings, contentDescription = null) }

                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 12.dp))
                        Spacer(Modifier.height(8.dp))

                        // Group 2: Support & Info
                        DrawerItem(
                            label = "What's New",
                            selected = current == Screen.WHATS_NEW,
                            showDot = hasUnreadWhatsNew && current != Screen.WHATS_NEW,
                            onClick = { onNavigate(Screen.WHATS_NEW) }
                        ) { Icon(Icons.Filled.Star, contentDescription = null) }

                        DrawerItem(
                            label = "Help & Feedback",
                            selected = current == Screen.HELP_FEEDBACK,
                            onClick = { onNavigate(Screen.HELP_FEEDBACK) }
                        ) { HelpIcon() }

                        DrawerItem(
                            label = "App Info",
                            selected = current == Screen.APP_INFO,
                            onClick = { onNavigate(Screen.APP_INFO) }
                        ) { Icon(Icons.Filled.Info, contentDescription = null) }

                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        },
        content = content
    )
}

@Composable
private fun DrawerItem(
    label: String,
    selected: Boolean,
    showDot: Boolean = false,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    val background = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    val foreground = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
    else MaterialTheme.colorScheme.onSurfaceVariant

    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .pressScale(interactionSource)
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides foreground) {
            icon()
            Spacer(Modifier.width(10.dp))
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (showDot) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondary)
                )
            }
        }
    }
}

@Composable
private fun WalletIcon() {
    val color = LocalContentColor.current
    Canvas(modifier = Modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val strokePx = 2.dp.toPx()

        // Outer wallet body
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.08f, h * 0.22f),
            size = Size(w * 0.84f, h * 0.60f),
            cornerRadius = CornerRadius(w * 0.12f),
            style = Stroke(strokePx)
        )

        // Wallet clasp
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.58f, h * 0.38f),
            size = Size(w * 0.34f, h * 0.28f),
            cornerRadius = CornerRadius(w * 0.08f),
            style = Stroke(strokePx)
        )

        // Clasp dot
        drawCircle(
            color = color,
            radius = w * 0.04f,
            center = Offset(w * 0.74f, h * 0.52f)
        )
    }
}

@Composable
private fun HelpIcon() {
    val color = LocalContentColor.current
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.15f)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            "?",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}

@Composable
private fun DonutIcon() {
    val color = LocalContentColor.current
    Canvas(modifier = Modifier.size(24.dp)) {
        val stroke = 4.dp.toPx()
        val arcSize = Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(stroke / 2, stroke / 2)
        drawArc(
            color = color.copy(alpha = 0.35f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(stroke)
        )
        drawArc(
            color = color,
            startAngle = -90f,
            sweepAngle = 250f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(stroke)
        )
    }
}

@Composable
private fun DrawerDropdownItem(
    label: String,
    selected: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    val background = if (selected && !expanded) MaterialTheme.colorScheme.primaryContainer
    else Color.Transparent
    val foreground = when {
        selected && !expanded -> MaterialTheme.colorScheme.onPrimaryContainer
        selected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val interactionSource = remember { MutableInteractionSource() }
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = easeOutTween(MOTION_DURATION_SHORT),
        label = "drawerArrowRotation"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .pressScale(interactionSource)
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides foreground) {
            icon()
            Spacer(Modifier.width(10.dp))
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = if (expanded) "Collapse $label" else "Expand $label",
                modifier = Modifier
                    .size(20.dp)
                    .rotate(arrowRotation)
            )
        }
    }
}

@Composable
private fun DrawerSubItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    val background = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    val foreground = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
    else MaterialTheme.colorScheme.onSurfaceVariant

    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 8.dp, top = 2.dp, bottom = 2.dp)
            .pressScale(interactionSource)
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides foreground) {
            icon()
            Spacer(Modifier.width(10.dp))
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun FamilyIcon(modifier: Modifier = Modifier.size(24.dp)) {
    val color = LocalContentColor.current
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // Secondary person (back right)
        drawCircle(
            color = color.copy(alpha = 0.65f),
            radius = w * 0.11f,
            center = Offset(w * 0.69f, h * 0.35f)
        )
        drawArc(
            color = color.copy(alpha = 0.65f),
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = true,
            topLeft = Offset(w * 0.50f, h * 0.54f),
            size = Size(w * 0.38f, h * 0.44f)
        )

        // Primary person (front left)
        drawCircle(
            color = color,
            radius = w * 0.135f,
            center = Offset(w * 0.37f, h * 0.31f)
        )
        drawArc(
            color = color,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = true,
            topLeft = Offset(w * 0.13f, h * 0.51f),
            size = Size(w * 0.48f, h * 0.52f)
        )
    }
}
