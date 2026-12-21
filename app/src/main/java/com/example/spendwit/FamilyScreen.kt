package com.example.spendwit

import android.util.Patterns
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.spendwit.data.Budget
import com.example.spendwit.data.Expense
import com.example.spendwit.data.FamilyMember
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val familyRelationships = listOf(
    "Child",
    "Grandchild",
    "Grandparent",
    "Other",
    "Parent",
    "Partner",
    "Sibling",
    "Spouse",
)

private enum class FamilyMemberTab(val label: String) {
    EXPENSES("Expenses"),
    INCOME("Income"),
    BUDGETS("Budgets"),
}

@Composable
fun FamilyScreen(
    onMenu: () -> Unit,
    viewModel: ExpenseViewModel = viewModel(),
) {
    val members by viewModel.familyMembers.collectAsState()
    val currentUser by viewModel.currentUser.collectAsState()
    val incomingRequests by viewModel.incomingFamilyRequests.collectAsState()
    val selectedMemberData by viewModel.selectedFamilyMemberData.collectAsState()

    val myEmail = currentUser?.email?.trim()?.lowercase(Locale.ROOT).orEmpty()

    var selectedMemberId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedMember = remember(members, selectedMemberId) {
        members.find { it.id == selectedMemberId }
    }

    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var editingMember by remember { mutableStateOf<FamilyMember?>(null) }
    var deletingMember by remember { mutableStateOf<FamilyMember?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(selectedMemberId) {
        val m = members.find { it.id == selectedMemberId }
        if (m != null) {
            viewModel.loadFamilyMemberData(m)
        } else {
            selectedMemberId = null
            viewModel.clearSelectedFamilyMemberData()
        }
    }

    BackHandler(enabled = selectedMember != null) {
        selectedMemberId = null
        viewModel.clearSelectedFamilyMemberData()
    }

    if (selectedMember != null) {
        FamilyMemberDetailView(
            member = selectedMember,
            dataState = selectedMemberData,
            onRefresh = { viewModel.loadFamilyMemberData(selectedMember) },
            onBack = {
                selectedMemberId = null
                viewModel.clearSelectedFamilyMemberData()
            },
        )
        return
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ScreenHeader(
                title = "Family",
                subtitle = "Link family by email to share expenses",
                onMenu = onMenu,
            )

            if (currentUser == null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            "Local Account",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "Connect your Google account in Settings to add family members and view shared expenses.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }

            if (incomingRequests.isNotEmpty()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "Approval Requests",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Approve to let each other view expenses, income, and budgets.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))

                        incomingRequests.forEachIndexed { index, request ->
                            var busy by remember(request.linkId) { mutableStateOf(false) }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .staggeredEntrance(index = index, key = request.linkId)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.secondaryContainer),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            request.requesterName.take(1).uppercase(),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            request.requesterName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            request.requesterEmail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "Added you as ${request.requesterRelationship}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    TactileOutlinedButton(
                                        onClick = {
                                            busy = true
                                            viewModel.declineFamilyRequest(request) { err ->
                                                busy = false
                                                if (err != null) actionError = err
                                            }
                                        },
                                        enabled = !busy,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text("Decline")
                                    }
                                    TactileButton(
                                        onClick = {
                                            busy = true
                                            viewModel.approveFamilyRequest(request) { err ->
                                                busy = false
                                                if (err != null) actionError = err
                                            }
                                        },
                                        enabled = !busy,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text("Approve")
                                    }
                                }
                            }
                            if (index < incomingRequests.lastIndex) {
                                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                            }
                        }
                    }
                }
            }

            // Summary & single Add Family Member button
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Household",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            when (members.size) {
                                0 -> "No family members added yet"
                                1 -> "1 family member"
                                else -> "${members.size} family members"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    TactileButton(
                        onClick = { showAddDialog = true },
                        enabled = currentUser != null,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Add Family Member")
                    }
                }
            }

            if (members.isEmpty()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "No Family Members Yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Enter a family member's SpendWit Google email ID to send an approval request. Once approved, you can both view each other's expenses.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "Family Members",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "Tap an approved member to view their expenses & budgets",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))

                        members.forEachIndexed { index, member ->
                            Box(
                                modifier = Modifier.staggeredEntrance(index = index, key = member.id)
                            ) {
                                FamilyMemberRow(
                                    member = member,
                                    onClick = { selectedMemberId = member.id },
                                    onEdit = { editingMember = member },
                                    onDelete = { deletingMember = member },
                                )
                            }
                            if (index < members.lastIndex) {
                                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddFamilyMemberDialog(
            myEmail = myEmail,
            existingEmails = members.map { it.email.trim().lowercase(Locale.ROOT) }.toSet(),
            onDismiss = { showAddDialog = false },
            onSubmit = { email, relationship, onComplete ->
                viewModel.addFamilyMember(email, relationship) { result ->
                    when (result) {
                        AddFamilyMemberResult.Success -> {
                            onComplete(null)
                            showAddDialog = false
                        }
                        is AddFamilyMemberResult.Error -> {
                            onComplete(result.message)
                        }
                    }
                }
            },
        )
    }

    editingMember?.let { member ->
        EditFamilyRelationshipDialog(
            member = member,
            onDismiss = { editingMember = null },
            onSave = { relationship ->
                viewModel.updateFamilyMemberRelationship(member, relationship)
                editingMember = null
            },
        )
    }

    deletingMember?.let { member ->
        AlertDialog(
            onDismissRequest = { deletingMember = null },
            title = { Text("Remove family member?") },
            text = {
                Text(
                    "\"${member.name}\" (${member.email.ifBlank { member.relationship }}) will be removed from your family list and expense sharing will stop.",
                )
            },
            confirmButton = {
                TactileTextButton(
                    onClick = {
                        viewModel.deleteFamilyMember(member)
                        deletingMember = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text("Remove") }
            },
            dismissButton = {
                TactileTextButton(onClick = { deletingMember = null }) { Text("Cancel") }
            },
        )
    }

    actionError?.let { msg ->
        AlertDialog(
            onDismissRequest = { actionError = null },
            title = { Text("Family Request") },
            text = { Text(msg) },
            confirmButton = {
                TactileTextButton(onClick = { actionError = null }) { Text("OK") }
            },
        )
    }
}

@Composable
private fun FamilyMemberRow(
    member: FamilyMember,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val isApproved = member.status == FamilyMember.STATUS_APPROVED

    val rowInteraction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(rowInteraction, pressedScale = 0.985f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = rowInteraction,
                indication = ripple(),
                onClick = onClick
            )
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                member.name.take(1).uppercase(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    member.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        member.relationship,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (member.email.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    member.email,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                if (isApproved) "Approved · Tap to view expenses" else "Pending approval",
                style = MaterialTheme.typography.labelSmall,
                color = if (isApproved) {
                    MaterialTheme.colorScheme.primary
                } else {
                    amberWarning()
                },
                fontWeight = FontWeight.SemiBold,
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            TactileIconButton(onClick = onEdit) {
                Icon(
                    Icons.Filled.Edit,
                    contentDescription = "Edit ${member.name}",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
            TactileIconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "Remove ${member.name}",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun FamilyMemberDetailView(
    member: FamilyMember,
    dataState: FamilyMemberDataState,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
) {
    var monthOffset by rememberSaveable(member.id) { mutableIntStateOf(0) }
    var tab by rememberSaveable(member.id) { mutableStateOf(FamilyMemberTab.EXPENSES) }

    val selectedMonth = remember(monthOffset) {
        YearMonth.now().plusMonths(monthOffset.toLong())
    }
    val monthLabel = remember(selectedMonth) {
        selectedMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))
    }
    val zone = ZoneId.systemDefault()
    val monthStart = remember(selectedMonth) {
        selectedMonth.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }
    val monthEnd = remember(selectedMonth) {
        selectedMonth.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ScreenHeader(
                title = (dataState as? FamilyMemberDataState.Ready)?.resolvedName ?: member.name,
                subtitle = listOfNotNull(
                    member.relationship,
                    member.email.takeIf { it.isNotBlank() },
                ).joinToString(" · "),
                onBack = onBack,
                trailing = {
                    TactileIconButton(onClick = onRefresh) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = "Refresh",
                            tint = Color.White,
                        )
                    }
                },
            )

            when (dataState) {
                FamilyMemberDataState.Idle,
                FamilyMemberDataState.Loading -> {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "Loading ${member.name}'s shared data…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                is FamilyMemberDataState.Info -> {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                dataState.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                dataState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(16.dp))
                            TactileButton(
                                onClick = onRefresh,
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(
                                    Icons.Filled.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Refresh")
                            }
                        }
                    }
                }

                is FamilyMemberDataState.Ready -> {
                    val monthExpenses = remember(dataState.expenses, monthStart, monthEnd) {
                        dataState.expenses.filter { it.occurrencesInMonth(monthStart, monthEnd, zone) > 0 }
                    }
                    val monthIncomes = remember(dataState.incomes, monthStart, monthEnd) {
                        dataState.incomes.filter { it.isActiveInMonth(monthStart, monthEnd) }
                    }
                    val activeBudgets = remember(dataState.budgets, monthStart, monthEnd) {
                        dataState.budgets.filter { b -> b.isActiveInMonth(monthStart, monthEnd) }
                    }

                    val totalIncome = remember(monthIncomes) { monthIncomes.sumOf { it.amountCents } }
                    val totalSpent = remember(monthExpenses, monthStart, monthEnd) {
                        monthExpenses.sumOf { it.amountInMonth(monthStart, monthEnd, zone) }
                    }
                    val remaining = totalIncome - totalSpent
                    val ratio = if (totalIncome > 0) {
                        (totalSpent.toFloat() / totalIncome).coerceIn(0f, 1f)
                    } else if (totalSpent > 0) {
                        1f
                    } else {
                        0f
                    }

                    // Month Switcher
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TactileIconButton(onClick = { monthOffset-- }) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                        contentDescription = "Previous Month",
                                    )
                                }
                                Text(
                                    monthLabel,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { monthOffset = 0 }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                                TactileIconButton(
                                    onClick = { if (monthOffset < 0) monthOffset++ },
                                    enabled = monthOffset < 0,
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = "Next Month",
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column {
                                    Text(
                                        "Income",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        formatMoney(totalIncome),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = incomeGreen(),
                                    )
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        "Spent",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        formatMoney(totalSpent),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = expenseRed(),
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        if (remaining >= 0) "Remaining" else "Overspent",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        formatMoney(kotlin.math.abs(remaining)),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (remaining >= 0) incomeGreen() else expenseRed(),
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            val animatedRatio by animateFloatAsState(
                                targetValue = ratio,
                                animationSpec = easeOutTween(MOTION_DURATION_LONG),
                                label = "memberBudgetRatio",
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(animatedRatio)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(
                                            if (totalSpent > totalIncome && totalIncome > 0) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            },
                                        ),
                                )
                            }
                        }
                    }

                    // Expenses | Income | Budgets toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FamilyMemberTab.entries.forEach { option ->
                            val selected = tab == option
                            val bg by animateColorAsState(
                                if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                animationSpec = easeOutTween(MOTION_DURATION_SHORT),
                                label = "tabBg",
                            )
                            val fg by animateColorAsState(
                                if (selected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                animationSpec = easeOutTween(MOTION_DURATION_SHORT),
                                label = "tabFg",
                            )
                            val tabInteraction = remember { MutableInteractionSource() }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .pressScale(tabInteraction, pressedScale = 0.96f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(bg)
                                    .clickable(
                                        interactionSource = tabInteraction,
                                        indication = ripple(),
                                    ) { tab = option }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    option.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = fg,
                                )
                            }
                        }
                    }

                    when (tab) {
                        FamilyMemberTab.EXPENSES -> {
                            if (monthExpenses.isEmpty()) {
                                EmptyMemberSectionCard("No expenses recorded in $monthLabel")
                            } else {
                                monthExpenses.forEachIndexed { index, expense ->
                                    val occurrences = expense.occurrencesInMonth(monthStart, monthEnd, zone)
                                    val daysLabel = if (expense.isRecurring) formatRecurringDaysLabel(expense.recurringDays) else ""
                                    val recurringInfo = when {
                                        !expense.isRecurring -> null
                                        occurrences > 1 && daysLabel.isNotBlank() ->
                                            "$daysLabel · $occurrences× (${formatMoney(expense.amountCents)} each)"
                                        daysLabel.isNotBlank() -> "Repeats: $daysLabel"
                                        else -> null
                                    }
                                    Box(
                                        modifier = Modifier.staggeredEntrance(
                                            index = index,
                                            key = "${monthOffset}_fe_${expense.id}",
                                        )
                                    ) {
                                        ReadOnlyTransactionCard(
                                            title = expense.name,
                                            category = expense.category,
                                            note = expense.note,
                                            dateMillis = expense.dateMillis,
                                            amountCents = expense.amountCents * occurrences,
                                            isIncome = false,
                                            isRecurring = expense.isRecurring,
                                            recurringInfo = recurringInfo,
                                        )
                                    }
                                }
                            }
                        }

                        FamilyMemberTab.INCOME -> {
                            if (monthIncomes.isEmpty()) {
                                EmptyMemberSectionCard("No income recorded in $monthLabel")
                            } else {
                                monthIncomes.forEachIndexed { index, income ->
                                    Box(
                                        modifier = Modifier.staggeredEntrance(
                                            index = index,
                                            key = "${monthOffset}_fi_${income.id}",
                                        )
                                    ) {
                                        ReadOnlyTransactionCard(
                                            title = income.name,
                                            category = income.category,
                                            note = income.note,
                                            dateMillis = income.dateMillis,
                                            amountCents = income.amountCents,
                                            isIncome = true,
                                            isRecurring = income.isRecurring,
                                        )
                                    }
                                }
                            }
                        }

                        FamilyMemberTab.BUDGETS -> {
                            if (activeBudgets.isEmpty()) {
                                EmptyMemberSectionCard("No budgets set for $monthLabel")
                            } else {
                                ReadOnlyBudgetsCard(
                                    budgets = activeBudgets,
                                    monthExpenses = monthExpenses,
                                    monthStart = monthStart,
                                    monthEnd = monthEnd,
                                    zone = zone,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyMemberSectionCard(message: String) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Text(
            message,
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ReadOnlyTransactionCard(
    title: String,
    category: String,
    note: String,
    dateMillis: Long,
    amountCents: Long,
    isIncome: Boolean,
    isRecurring: Boolean = false,
    recurringInfo: String? = null,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    category.take(1),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (isRecurring) {
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                "Recurring",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                Text(
                    category,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!recurringInfo.isNullOrBlank()) {
                    Text(
                        recurringInfo,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (note.isNotBlank()) {
                    Text(note, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    formatDate(dateMillis),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium,
                )
            }

            Text(
                (if (isIncome) "+" else "-") + formatMoney(amountCents),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (isIncome) incomeGreen() else expenseRed(),
            )
        }
    }
}

@Composable
private fun ReadOnlyBudgetsCard(
    budgets: List<Budget>,
    monthExpenses: List<Expense>,
    monthStart: Long,
    monthEnd: Long,
    zone: ZoneId,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            budgets.forEachIndexed { index, budget ->
                val spent = monthExpenses
                    .filter { it.category == budget.category }
                    .sumOf { it.amountInMonth(monthStart, monthEnd, zone) }
                val pct = if (budget.limitCents > 0) (spent.toFloat() / budget.limitCents).coerceIn(0f, 1f) else 0f
                val remaining = budget.limitCents - spent
                val barColor = when {
                    pct >= 1.0f -> MaterialTheme.colorScheme.error
                    pct >= 0.75f -> com.example.spendwit.ui.theme.Amber
                    else -> MaterialTheme.colorScheme.primary
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            budget.category,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        if (budget.isRecurring) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    "Recurring",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                    if (budget.isRecurring && (budget.recurringStartDateMillis != null || budget.recurringEndDateMillis != null)) {
                        val startLabel = budget.recurringStartDateMillis?.let(::formatDate) ?: "Start"
                        val endLabel = budget.recurringEndDateMillis?.let(::formatDate) ?: "Ongoing"
                        Text(
                            "$startLabel – $endLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "${formatMoney(spent)} spent of ${formatMoney(budget.limitCents)} limit",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                val animatedPct by animateFloatAsState(
                    targetValue = pct,
                    animationSpec = easeOutTween(MOTION_DURATION_LONG),
                    label = "readOnlyBudgetBar",
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(animatedPct)
                            .clip(RoundedCornerShape(4.dp))
                            .background(barColor),
                    )
                }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (remaining >= 0) {
                            "${formatMoney(remaining)} remaining"
                        } else {
                            "Over budget by ${formatMoney(-remaining)}!"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (remaining >= 0) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                }

                if (index < budgets.lastIndex) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun AddFamilyMemberDialog(
    myEmail: String,
    existingEmails: Set<String>,
    onDismiss: () -> Unit,
    onSubmit: (email: String, relationship: String, onComplete: (String?) -> Unit) -> Unit,
) {
    var email by remember { mutableStateOf("") }
    var relationship by remember { mutableStateOf(familyRelationships.first()) }
    var submitting by remember { mutableStateOf(false) }
    var serverError by remember { mutableStateOf<String?>(null) }

    val normalizedEmail = email.trim().lowercase(Locale.ROOT)
    val localValidationError = when {
        normalizedEmail.isEmpty() -> null
        !Patterns.EMAIL_ADDRESS.matcher(normalizedEmail).matches() -> "Enter a valid email address"
        myEmail.isNotBlank() && normalizedEmail == myEmail -> "You can't add your own email"
        normalizedEmail in existingEmails -> "This email is already in your family list"
        else -> null
    }
    val errorText = localValidationError ?: serverError
    val canSubmit = !submitting && normalizedEmail.isNotEmpty() && localValidationError == null

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = { Text("Add Family Member") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = email,
                    onValueChange = {
                        email = it
                        serverError = null
                    },
                    enabled = !submitting,
                    label = { RequiredLabel("Email ID") },
                    singleLine = true,
                    isError = errorText != null,
                    supportingText = {
                        Text(errorText ?: "Name is fetched automatically from their SpendWit account")
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))

                DropdownField(
                    label = "Relationship",
                    options = familyRelationships,
                    selected = relationship,
                    onSelected = { relationship = it },
                    enabled = !submitting,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TactileTextButton(
                onClick = {
                    submitting = true
                    serverError = null
                    onSubmit(normalizedEmail, relationship) { err ->
                        submitting = false
                        if (err != null) serverError = err
                    }
                },
                enabled = canSubmit,
            ) {
                if (submitting) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text("Send Request")
                }
            }
        },
        dismissButton = {
            TactileTextButton(onClick = onDismiss, enabled = !submitting) { Text("Cancel") }
        },
    )
}

@Composable
private fun EditFamilyRelationshipDialog(
    member: FamilyMember,
    onDismiss: () -> Unit,
    onSave: (relationship: String) -> Unit,
) {
    var relationship by remember { mutableStateOf(member.relationship) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Family Member") },
        text = {
            Column {
                Text(
                    member.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (member.email.isNotBlank()) {
                    Text(
                        member.email,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(12.dp))
                DropdownField(
                    label = "Relationship",
                    options = familyRelationships,
                    selected = relationship,
                    onSelected = { relationship = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TactileTextButton(onClick = { onSave(relationship) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TactileTextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
