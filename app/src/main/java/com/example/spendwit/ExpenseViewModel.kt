package com.example.spendwit

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.spendwit.data.AppDatabase
import com.example.spendwit.data.Budget
import com.example.spendwit.data.CustomCategory
import com.example.spendwit.data.Expense
import com.example.spendwit.data.FamilyMember
import com.example.spendwit.data.Income
import com.example.spendwit.data.LocalRegistrationCooldown
import com.example.spendwit.data.ProfileState
import com.example.spendwit.data.UserPreferences
import com.example.spendwit.data.UserProfile
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.example.spendwit.data.ThemeMode
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

class ExpenseViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getInstance(application)
    private val expenseDao = db.expenseDao()
    private val incomeDao = db.incomeDao()
    private val familyMemberDao = db.familyMemberDao()
    private val customCategoryDao = db.customCategoryDao()
    private val prefs = UserPreferences(application)

    private val auth = FirebaseAuth.getInstance()

    // The signed-in Google account, or null when nobody is signed in
    val currentUser: StateFlow<FirebaseUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, auth.currentUser)

    val expenses: StateFlow<List<Expense>> = expenseDao.getAllExpenses()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val incomes: StateFlow<List<Income>> = incomeDao.getAllIncomes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val customCategories: StateFlow<List<CustomCategory>> =
        customCategoryDao.getAllCustomCategories()
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val expenseCategories: StateFlow<List<String>> = customCategories
        .map { list ->
            val custom = list.filter { it.type == CustomCategory.TYPE_EXPENSE }.map { it.name }
            Categories.mergeWithCustom(Categories.expense, custom)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Categories.expense)

    val incomeCategories: StateFlow<List<String>> = customCategories
        .map { list ->
            val custom = list.filter { it.type == CustomCategory.TYPE_INCOME }.map { it.name }
            Categories.mergeWithCustom(Categories.income, custom)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Categories.income)

    private suspend fun saveCustomCategoryIfNeeded(type: String, category: String) {
        val normalized = Categories.normalizeCustomName(category)
        if (normalized.isBlank() || Categories.isOther(normalized)) return
        val defaults = if (type == CustomCategory.TYPE_EXPENSE) Categories.expense else Categories.income
        if (defaults.any { it.equals(normalized, ignoreCase = true) }) return
        val id = CustomCategory.makeId(type, normalized)
        val existing = customCategoryDao.getById(id)
        if (existing != null && !existing.deleted) return
        customCategoryDao.insert(
            CustomCategory(
                id = id,
                name = normalized,
                type = type,
                updatedAt = System.currentTimeMillis(),
                deleted = false,
                dirty = true
            )
        )
    }

    val profileState: StateFlow<ProfileState> = prefs.profile
        .map { if (it == null) ProfileState.Missing else ProfileState.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ProfileState.Loading)

    // null = still loading from disk
    val fingerprintLock: StateFlow<Boolean?> = prefs.fingerprintLock
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setFingerprintLock(enabled: Boolean) {
        viewModelScope.launch { prefs.setFingerprintLock(enabled) }
    }

    val localRegisterCooldownUntilMs: StateFlow<Long> = prefs.localRegisterState
        .map { (lastMs, count) ->
            val now = System.currentTimeMillis()
            val remaining = LocalRegistrationCooldown.computeRemainingMs(now, lastMs, count)
            if (remaining > 0L) now + remaining else 0L
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0L)

    // Saves the profile and the fingerprint choice together
    fun register(profile: UserProfile, lockEnabled: Boolean) {
        viewModelScope.launch {
            if (profile.email.isBlank()) {
                val (lastMs, count) = prefs.localRegisterState.first()
                val remaining = LocalRegistrationCooldown.computeRemainingMs(
                    nowMs = System.currentTimeMillis(),
                    lastRegisterMs = lastMs,
                    attemptsInWindow = count
                )
                if (remaining > 0L) return@launch
                prefs.recordLocalRegistration()
            }
            prefs.save(profile)
            prefs.setFingerprintLock(lockEnabled)
        }
    }

    val themeMode: StateFlow<ThemeMode> = prefs.themeMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefs.setThemeMode(mode) }
    }

    fun saveProfile(profile: UserProfile) {
        viewModelScope.launch { prefs.save(profile) }
    }

    fun linkGoogleAccount(googleUser: FirebaseUser) {
        viewModelScope.launch {
            val googleProfile = GoogleAuth.profileOf(googleUser)
            val existingName = prefs.profile.first()?.name?.trim()?.takeIf { it.isNotBlank() }
            val merged = if (existingName != null) {
                googleProfile.copy(name = existingName)
            } else {
                googleProfile
            }
            prefs.save(merged)
            syncNow()
        }
    }

    // ---- Reminders ----
    val remindersEnabled: StateFlow<Boolean> = prefs.remindersEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val reminderIntervalHours: StateFlow<Int> = prefs.reminderIntervalHours
        .stateIn(viewModelScope, SharingStarted.Eagerly, 1)

    val reminderStartHour: StateFlow<Int> = prefs.reminderStartHour
        .stateIn(viewModelScope, SharingStarted.Eagerly, 9)

    val reminderEndHour: StateFlow<Int> = prefs.reminderEndHour
        .stateIn(viewModelScope, SharingStarted.Eagerly, 21)

    fun setRemindersEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setRemindersEnabled(enabled)
            if (enabled) {
                val interval = prefs.reminderIntervalHours.first()
                ReminderManager.scheduleReminder(getApplication(), interval)
            } else {
                ReminderManager.cancelReminder(getApplication())
            }
        }
    }

    fun setReminderIntervalHours(hours: Int) {
        viewModelScope.launch {
            prefs.setReminderIntervalHours(hours)
            if (prefs.remindersEnabled.first()) {
                ReminderManager.scheduleReminder(getApplication(), hours)
            }
        }
    }

    fun setReminderStartHour(hour: Int) {
        viewModelScope.launch { prefs.setReminderStartHour(hour) }
    }

    fun setReminderEndHour(hour: Int) {
        viewModelScope.launch { prefs.setReminderEndHour(hour) }
    }

    // ---- What's New ----
    val currentReleaseVersion = "v3.1"

    val hasUnreadWhatsNew: StateFlow<Boolean> = prefs.whatsNewViewedVersion
        .map { it != currentReleaseVersion }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun markWhatsNewViewed() {
        viewModelScope.launch {
            prefs.setWhatsNewViewedVersion(currentReleaseVersion)
        }
    }

    // ---- Expenses ----
    fun addExpense(
        name: String,
        category: String,
        amountCents: Long,
        dateMillis: Long,
        note: String,
        isRecurring: Boolean = false,
        recurringStartDateMillis: Long? = null,
        recurringEndDateMillis: Long? = null,
        recurringDays: String = ""
    ) {
        viewModelScope.launch {
            val newExpense = Expense(
                name = name,
                category = category,
                amountCents = amountCents,
                note = note,
                dateMillis = dateMillis,
                isRecurring = isRecurring,
                recurringStartDateMillis = recurringStartDateMillis,
                recurringEndDateMillis = recurringEndDateMillis,
                recurringDays = recurringDays
            )
            expenseDao.insert(newExpense)
            saveCustomCategoryIfNeeded(CustomCategory.TYPE_EXPENSE, category)
            checkBudgetThresholds(newExpense)
        }
    }

    fun updateExpense(expense: Expense) {
        viewModelScope.launch {
            expenseDao.update(expense.copy(updatedAt = System.currentTimeMillis(), dirty = true))
            saveCustomCategoryIfNeeded(CustomCategory.TYPE_EXPENSE, expense.category)
            checkBudgetThresholds(expense)
        }
    }

    fun deleteExpense(expense: Expense) {
        // Marked as deleted, not removed, so the deletion can be backed up
        viewModelScope.launch {
            expenseDao.update(
                expense.copy(deleted = true, updatedAt = System.currentTimeMillis(), dirty = true)
            )
        }
    }

    // ---- Budgets ----
    private val budgetDao = db.budgetDao()

    val budgets: StateFlow<List<Budget>> = budgetDao.getAllBudgets()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setBudget(
        category: String,
        limitCents: Long,
        monthStartMillis: Long,
        isRecurring: Boolean = false,
        recurringStartDateMillis: Long? = null,
        recurringEndDateMillis: Long? = null
    ) {
        viewModelScope.launch {
            val existing = budgets.value.find {
                !it.deleted && it.category == category && it.monthStartMillis == monthStartMillis
            }
            if (existing != null) {
                budgetDao.update(
                    existing.copy(
                        limitCents = limitCents,
                        isRecurring = isRecurring,
                        recurringStartDateMillis = recurringStartDateMillis,
                        recurringEndDateMillis = recurringEndDateMillis,
                        updatedAt = System.currentTimeMillis(),
                        dirty = true
                    )
                )
            } else {
                budgetDao.insert(
                    Budget(
                        category = category,
                        limitCents = limitCents,
                        monthStartMillis = monthStartMillis,
                        isRecurring = isRecurring,
                        recurringStartDateMillis = recurringStartDateMillis,
                        recurringEndDateMillis = recurringEndDateMillis
                    )
                )
            }
        }
    }

    fun deleteBudget(budget: Budget) {
        viewModelScope.launch {
            budgetDao.update(
                budget.copy(deleted = true, updatedAt = System.currentTimeMillis(), dirty = true)
            )
        }
    }

    private fun checkBudgetThresholds(expense: Expense) {
        viewModelScope.launch {
            val zone = java.time.ZoneId.systemDefault()
            val targetDateMillis = if (expense.isRecurring) {
                val now = System.currentTimeMillis()
                val start = expense.recurringStartDateMillis ?: expense.dateMillis
                val end = expense.recurringEndDateMillis ?: Long.MAX_VALUE
                if (now in start..end) now else start
            } else {
                expense.dateMillis
            }
            val expenseDate = java.time.Instant.ofEpochMilli(targetDateMillis).atZone(zone).toLocalDate()
            val monthStart = java.time.YearMonth.of(expenseDate.year, expenseDate.month)
                .atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val monthEnd = java.time.YearMonth.of(expenseDate.year, expenseDate.month)
                .plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

            val activeBudget = budgets.value.find { b ->
                !b.deleted && b.category == expense.category && b.isActiveInMonth(monthStart, monthEnd)
            } ?: return@launch

            if (activeBudget.limitCents <= 0) return@launch

            val categorySpent = expenses.value.filter { e ->
                !e.deleted && e.category == expense.category
            }.sumOf { e -> e.amountInMonth(monthStart, monthEnd, zone) }

            val pct = (categorySpent * 100) / activeBudget.limitCents
            val milestone = when {
                pct >= 100 -> 100
                pct >= 90 -> 90
                pct >= 75 -> 75
                pct >= 50 -> 50
                else -> 0
            }

            if (milestone > activeBudget.lastNotifiedThreshold) {
                val title: String
                val body: String
                when (milestone) {
                    100 -> {
                        title = "100% Budget Reached! 🛑"
                        body = "You've reached 100% of your ${expense.category} budget limit (${formatMoney(categorySpent)})."
                    }
                    90 -> {
                        title = "90% Budget Limit Warning 🚨"
                        body = "Warning! You've used 90% of your ${expense.category} budget."
                    }
                    75 -> {
                        title = "75% Budget Used ⚠️"
                        body = "Heads up! You've used 75% of your ${expense.category} budget."
                    }
                    else -> {
                        title = "50% Budget Used ⚠️"
                        body = "You've used 50% of your ${expense.category} budget."
                    }
                }

                ReminderManager.sendBudgetNotification(getApplication(), title, body, activeBudget.id.hashCode())
                budgetDao.update(
                    activeBudget.copy(
                        lastNotifiedThreshold = milestone,
                        updatedAt = System.currentTimeMillis(),
                        dirty = true
                    )
                )
            }
        }
    }

    // ---- Income ----
    fun addIncome(
        name: String,
        category: String,
        amountCents: Long,
        dateMillis: Long,
        note: String,
        isRecurring: Boolean = false,
        recurringStartDateMillis: Long? = null,
        recurringEndDateMillis: Long? = null
    ) {
        viewModelScope.launch {
            incomeDao.insert(
                Income(
                    name = name,
                    category = category,
                    amountCents = amountCents,
                    note = note,
                    dateMillis = dateMillis,
                    isRecurring = isRecurring,
                    recurringStartDateMillis = recurringStartDateMillis,
                    recurringEndDateMillis = recurringEndDateMillis
                )
            )
            saveCustomCategoryIfNeeded(CustomCategory.TYPE_INCOME, category)
        }
    }

    fun updateIncome(income: Income) {
        viewModelScope.launch {
            incomeDao.update(income.copy(updatedAt = System.currentTimeMillis(), dirty = true))
            saveCustomCategoryIfNeeded(CustomCategory.TYPE_INCOME, income.category)
        }
    }

    fun deleteIncome(income: Income) {
        viewModelScope.launch {
            incomeDao.update(
                income.copy(deleted = true, updatedAt = System.currentTimeMillis(), dirty = true)
            )
        }
    }

    // ---- Family ----
    val familyMembers: StateFlow<List<FamilyMember>> = familyMemberDao.getAllFamilyMembers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _incomingFamilyRequests = MutableStateFlow<List<FamilyLinkRequest>>(emptyList())
    val incomingFamilyRequests: StateFlow<List<FamilyLinkRequest>> = _incomingFamilyRequests.asStateFlow()

    private val _selectedFamilyMemberData =
        MutableStateFlow<FamilyMemberDataState>(FamilyMemberDataState.Idle)
    val selectedFamilyMemberData: StateFlow<FamilyMemberDataState> =
        _selectedFamilyMemberData.asStateFlow()

    private val _familyInsightsData =
        MutableStateFlow<FamilyInsightsDataState>(FamilyInsightsDataState.Idle)
    val familyInsightsData: StateFlow<FamilyInsightsDataState> =
        _familyInsightsData.asStateFlow()

    fun addFamilyMember(
        email: String,
        relationship: String,
        onResult: (AddFamilyMemberResult) -> Unit
    ) {
        viewModelScope.launch {
            onResult(syncManager.sendFamilyRequest(email, relationship))
        }
    }

    fun approveFamilyRequest(
        request: FamilyLinkRequest,
        onError: (String?) -> Unit
    ) {
        viewModelScope.launch {
            onError(syncManager.approveFamilyRequest(request))
        }
    }

    fun declineFamilyRequest(
        request: FamilyLinkRequest,
        onError: (String?) -> Unit
    ) {
        viewModelScope.launch {
            onError(syncManager.declineFamilyRequest(request))
        }
    }

    fun updateFamilyMemberRelationship(member: FamilyMember, relationship: String) {
        viewModelScope.launch {
            familyMemberDao.update(
                member.copy(
                    relationship = relationship,
                    updatedAt = System.currentTimeMillis(),
                    dirty = true
                )
            )
        }
    }

    fun deleteFamilyMember(member: FamilyMember) {
        viewModelScope.launch {
            syncManager.removeFamilyMember(member)
        }
    }

    fun loadFamilyMemberData(member: FamilyMember) {
        viewModelScope.launch {
            _selectedFamilyMemberData.value = FamilyMemberDataState.Loading
            _selectedFamilyMemberData.value = syncManager.loadFamilyMemberData(member)
        }
    }

    fun clearSelectedFamilyMemberData() {
        _selectedFamilyMemberData.value = FamilyMemberDataState.Idle
    }

    private var lastFamilyInsightsKey: String? = null
    private var lastFamilyInsightsLoadedAtMs: Long = 0L
    private var familyInsightsInFlight = false

    fun loadFamilyInsightsData(force: Boolean = false, memberKey: String = "") {
        val now = System.currentTimeMillis()
        val cacheFresh = lastFamilyInsightsKey == memberKey &&
            _familyInsightsData.value is FamilyInsightsDataState.Ready &&
            (now - lastFamilyInsightsLoadedAtMs) < 60_000L

        if (!force && (familyInsightsInFlight || cacheFresh)) return
        familyInsightsInFlight = true
        viewModelScope.launch {
            if (_familyInsightsData.value !is FamilyInsightsDataState.Ready || force) {
                _familyInsightsData.value = FamilyInsightsDataState.Loading
            }
            try {
                val latestMembers = familyMemberDao.getAllFamilyMembers().first()
                val result = syncManager.loadAllFamilyInsightsData(latestMembers)
                _familyInsightsData.value = result
                if (result is FamilyInsightsDataState.Ready) {
                    lastFamilyInsightsKey = memberKey
                    lastFamilyInsightsLoadedAtMs = System.currentTimeMillis()
                }
            } finally {
                familyInsightsInFlight = false
            }
        }
    }

    // ---- Cloud backup ----
    private val syncManager = SyncManager(application)

    private val _syncStatus = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    // When the last successful backup finished (0 = never)
    val lastSync: StateFlow<Long> = prefs.lastSync
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0L)

    fun syncNow() {
        viewModelScope.launch {
            if (auth.currentUser == null) return@launch
            _syncStatus.value = SyncStatus.Syncing
            when (val result = syncManager.sync()) {
                SyncResult.Success -> _syncStatus.value = SyncStatus.Idle
                is SyncResult.Failure -> _syncStatus.value = SyncStatus.Failed(result.message)
                SyncResult.Busy -> Unit // another sync is already running and will update the status
            }
        }
    }

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private fun startAutoSync() {
        // Signing in, or opening the app while signed in: download anything new, then upload changes
        viewModelScope.launch {
            currentUser.map { it?.uid }.distinctUntilChanged().collect { uid ->
                if (uid != null) syncNow()
            }
        }
        // Listen in real time for family approval requests & status updates
        viewModelScope.launch {
            currentUser
                .map { it?.uid }
                .distinctUntilChanged()
                .flatMapLatest { uid ->
                    if (uid == null) flowOf(null to emptyList())
                    else syncManager.observeFamilyLinks(uid).map { uid to it }
                }
                .collect { (uid, links) ->
                    if (uid == null) {
                        _incomingFamilyRequests.value = emptyList()
                    } else {
                        syncManager.processFamilyLinksSnapshot(uid, links)
                        _incomingFamilyRequests.value = links.filter {
                            it.targetUid == uid && it.status == SyncManager.STATUS_PENDING
                        }
                    }
                }
        }
        // A few seconds after any change on this phone, upload it
        viewModelScope.launch {
            combine(
                currentUser,
                expenseDao.dirtyCount(),
                incomeDao.dirtyCount(),
                budgetDao.dirtyCount(),
                familyMemberDao.dirtyCount(),
                customCategoryDao.dirtyCount()
            ) { values ->
                val user = values[0]
                if (user != null) {
                    (values[1] as Int) + (values[2] as Int) + (values[3] as Int) +
                        (values[4] as Int) + (values[5] as Int)
                } else 0
            }
                .debounce(3_000)
                .collect { pending -> if (pending > 0) syncNow() }
        }
    }

    // ---- Account ----
    val pendingChanges: StateFlow<Int> =
        combine(
            expenseDao.dirtyCount(),
            incomeDao.dirtyCount(),
            budgetDao.dirtyCount(),
            familyMemberDao.dirtyCount(),
            customCategoryDao.dirtyCount()
        ) { e, i, b, f, c -> e + i + b + f + c }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    // Empties this phone: entries, profile, and the sync bookmarks
    private suspend fun clearLocalData(uid: String?) {
        withContext(Dispatchers.IO) { db.clearAllTables() }
        prefs.clearAccountData(uid)
    }

    private suspend fun forgetGoogleSession() {
        try {
            CredentialManager.create(getApplication<Application>())
                .clearCredentialState(ClearCredentialStateRequest())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not critical
        }
    }

    // onDone(true) = signed out.
    // onDone(false) = the latest changes couldn't be backed up, and nothing was changed.
    // Call again with force = true to sign out anyway.
    fun signOut(force: Boolean, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val uid = auth.currentUser?.uid
            if (!force) {
                syncManager.sync(waitIfBusy = true)
                val remaining = expenseDao.dirtyCount().first() +
                    incomeDao.dirtyCount().first() +
                    budgetDao.dirtyCount().first() +
                    familyMemberDao.dirtyCount().first() +
                    customCategoryDao.dirtyCount().first()
                if (remaining > 0) {
                    onDone(false)
                    return@launch
                }
            }
            syncManager.runExclusive {
                auth.signOut()
                currentUser.first { it == null } // wait until the app knows nobody is signed in
                clearLocalData(uid)
            }
            forgetGoogleSession()
            _syncStatus.value = SyncStatus.Idle
            _familyInsightsData.value = FamilyInsightsDataState.Idle
            lastFamilyInsightsKey = null
            lastFamilyInsightsLoadedAtMs = 0L
            onDone(true)
        }
    }

    sealed interface DeleteAccountResult {
        data object Success : DeleteAccountResult
        data object NeedsReauth : DeleteAccountResult
        data class Error(val message: String) : DeleteAccountResult
    }

    fun deleteAccount(onDone: (DeleteAccountResult) -> Unit) {
        viewModelScope.launch {
            val user = auth.currentUser
            if (user == null) {
                onDone(DeleteAccountResult.Error("You're not signed in."))
                return@launch
            }
            try {
                syncManager.runExclusive {
                    syncManager.deleteCloudData(user.uid)
                    user.delete().await()
                    auth.signOut()
                    currentUser.first { it == null }
                    clearLocalData(user.uid)
                }
                forgetGoogleSession()
                _syncStatus.value = SyncStatus.Idle
                _familyInsightsData.value = FamilyInsightsDataState.Idle
                lastFamilyInsightsKey = null
                lastFamilyInsightsLoadedAtMs = 0L
                onDone(DeleteAccountResult.Success)
            } catch (e: CancellationException) {
                throw e
            } catch (_: FirebaseAuthRecentLoginRequiredException) {
                onDone(DeleteAccountResult.NeedsReauth)
            } catch (e: Exception) {
                Log.w("SpendWitAccount", "Delete account failed", e)
                onDone(
                    DeleteAccountResult.Error(
                        "Couldn't delete the account. Check your internet connection and try again."
                    )
                )
            }
        }
    }

    init {
        startAutoSync()
        viewModelScope.launch {
            if (prefs.remindersEnabled.first()) {
                val interval = prefs.reminderIntervalHours.first()
                ReminderManager.scheduleReminder(getApplication(), interval)
            }
        }
    }
}