package com.example.spendwit

import android.content.Context
import android.util.Log
import android.util.Patterns
import androidx.room.withTransaction
import com.example.spendwit.data.AppDatabase
import com.example.spendwit.data.Budget
import com.example.spendwit.data.CustomCategory
import com.example.spendwit.data.Expense
import com.example.spendwit.data.FamilyMember
import com.example.spendwit.data.Income
import com.example.spendwit.data.UserPreferences
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.util.Date
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

sealed interface SyncResult {
    data object Success : SyncResult
    data object Busy : SyncResult
    data class Failure(val message: String) : SyncResult
}

sealed interface SyncStatus {
    data object Idle : SyncStatus
    data object Syncing : SyncStatus
    data class Failed(val message: String) : SyncStatus
}

data class FamilyLinkRequest(
    val linkId: String,
    val requesterUid: String,
    val requesterEmail: String,
    val requesterName: String,
    val requesterRelationship: String,
    val targetUid: String,
    val targetEmail: String,
    val targetName: String,
    val targetRelationship: String,
    val status: String,
    val updatedAt: Long
)

sealed interface AddFamilyMemberResult {
    data object Success : AddFamilyMemberResult
    data class Error(val message: String) : AddFamilyMemberResult
}

sealed interface FamilyMemberDataState {
    data object Idle : FamilyMemberDataState
    data object Loading : FamilyMemberDataState
    data class Ready(
        val expenses: List<Expense>,
        val incomes: List<Income>,
        val budgets: List<Budget>,
        val resolvedName: String
    ) : FamilyMemberDataState
    data class Info(val title: String, val message: String) : FamilyMemberDataState
}

sealed interface FamilyInsightsDataState {
    data object Idle : FamilyInsightsDataState
    data object Loading : FamilyInsightsDataState
    data class Ready(
        val expenses: List<Expense>,
        val incomes: List<Income>,
        val memberNames: List<String>
    ) : FamilyInsightsDataState
    data class Info(val title: String, val message: String) : FamilyInsightsDataState
}

internal data class MemberInsightPayload(
    val uid: String,
    val name: String,
    val expenses: List<Expense>,
    val incomes: List<Income>
)

internal fun mergeFamilyInsightsPayloads(
    payloads: List<MemberInsightPayload>,
    excludeUid: String? = null
): Triple<List<Expense>, List<Income>, List<String>> {
    val distinct = payloads
        .filter { it.uid.isNotBlank() && it.uid != excludeUid }
        .distinctBy { it.uid }
    val expenses = distinct
        .flatMap { it.expenses }
        .filter { !it.deleted }
        .sortedByDescending { it.dateMillis }
    val incomes = distinct
        .flatMap { it.incomes }
        .filter { !it.deleted }
        .sortedByDescending { it.dateMillis }
    val names = distinct.map { it.name }.filter { it.isNotBlank() }
    return Triple(expenses, incomes, names)
}

// Copies changes between the phone database and Firestore.
// The phone is the main copy; when both sides changed the same entry, the newer one wins.
class SyncManager(context: Context) {
    private val appContext = context.applicationContext
    private val db = AppDatabase.getInstance(appContext)
    private val prefs = UserPreferences(appContext)
    private val firestore = FirebaseFirestore.getInstance()
    private val running = Mutex()

    suspend fun sync(waitIfBusy: Boolean = false): SyncResult {
        val user = FirebaseAuth.getInstance().currentUser
            ?: return SyncResult.Failure("Not signed in")
        if (waitIfBusy) running.lock() else if (!running.tryLock()) return SyncResult.Busy

        return try {
            withTimeout(60_000) {
                pull(user.uid)   // also proves we're online
                push(user.uid)
                syncUserDirectory(user.uid)
            }
            prefs.setLastSync(System.currentTimeMillis())
            SyncResult.Success
        } catch (e: TimeoutCancellationException) {
            SyncResult.Failure("Backup timed out. Check your internet connection.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Sync failed", e)
            SyncResult.Failure(friendlyMessage(e))
        } finally {
            running.unlock()
        }
    }

    // Runs a block while no backup can start, so nothing is uploaded halfway through sign-out or deletion
    suspend fun <T> runExclusive(block: suspend () -> T): T = running.withLock { block() }

    // Deletes everything this account has stored in the cloud
    suspend fun deleteCloudData(uid: String) {
        withTimeout(60_000) {
            val email = FirebaseAuth.getInstance().currentUser?.email
                ?.trim()?.lowercase(Locale.ROOT).orEmpty()

            for (name in listOf("expenses", "incomes", "budgets", "family_members", "custom_categories")) {
                while (true) {
                    val docs = col(uid, name).limit(400).get(Source.SERVER).await()
                    if (docs.isEmpty) break
                    val batch = firestore.batch()
                    docs.documents.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
            }
            runCatching {
                val links = firestore.collection("family_links")
                    .whereArrayContains("participants", uid)
                    .get(Source.SERVER)
                    .await()
                if (!links.isEmpty) {
                    val batch = firestore.batch()
                    links.documents.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
            }
            runCatching {
                firestore.collection("users").document(uid).delete().await()
            }
            if (email.isNotBlank()) {
                runCatching {
                    firestore.collection("user_index").document(email).delete().await()
                }
            }
        }
    }

    private fun col(uid: String, name: String) =
        firestore.collection("users").document(uid).collection(name)

    // ---- Cloud -> phone (parallel fetches + batched Room writes, no N+1) ----
    private suspend fun pull(uid: String) {
        val previous = prefs.lastPull(uid)
        // A small overlap so nothing slips through; entries already up to date are skipped below
        val since = Timestamp(Date(maxOf(0L, previous - 5_000)))

        val (expenseDocs, incomeDocs, budgetDocs, familyDocs, customCategoryDocs) = coroutineScope {
            val expDeferred = async {
                col(uid, "expenses").whereGreaterThan("serverUpdatedAt", since).get(Source.SERVER).await()
            }
            val incDeferred = async {
                col(uid, "incomes").whereGreaterThan("serverUpdatedAt", since).get(Source.SERVER).await()
            }
            val budDeferred = async {
                col(uid, "budgets").whereGreaterThan("serverUpdatedAt", since).get(Source.SERVER).await()
            }
            val famDeferred = async {
                col(uid, "family_members").whereGreaterThan("serverUpdatedAt", since).get(Source.SERVER).await()
            }
            val catDeferred = async {
                col(uid, "custom_categories").whereGreaterThan("serverUpdatedAt", since).get(Source.SERVER).await()
            }
            listOf(
                expDeferred.await(),
                incDeferred.await(),
                budDeferred.await(),
                famDeferred.await(),
                catDeferred.await()
            )
        }

        var newest = previous
        val remoteExpenses = expenseDocs.mapNotNull { doc ->
            newest = maxOf(newest, doc.serverMillis())
            doc.toExpense()
        }
        val remoteIncomes = incomeDocs.mapNotNull { doc ->
            newest = maxOf(newest, doc.serverMillis())
            doc.toIncome()
        }
        val remoteBudgets = budgetDocs.mapNotNull { doc ->
            newest = maxOf(newest, doc.serverMillis())
            doc.toBudget()
        }
        val remoteMembers = familyDocs.mapNotNull { doc ->
            newest = maxOf(newest, doc.serverMillis())
            doc.toFamilyMember()
        }
        val remoteCustomCategories = customCategoryDocs.mapNotNull { doc ->
            newest = maxOf(newest, doc.serverMillis())
            doc.toCustomCategory()
        }

        db.withTransaction {
            if (remoteExpenses.isNotEmpty()) {
                val localMap = remoteExpenses.map { it.id }.chunked(400)
                    .flatMap { db.expenseDao().getByIds(it) }
                    .associateBy { it.id }
                val toUpsert = remoteExpenses.filter { remote ->
                    val local = localMap[remote.id]
                    local == null || remote.updatedAt > local.updatedAt
                }
                if (toUpsert.isNotEmpty()) db.expenseDao().insertAll(toUpsert)
            }
            if (remoteIncomes.isNotEmpty()) {
                val localMap = remoteIncomes.map { it.id }.chunked(400)
                    .flatMap { db.incomeDao().getByIds(it) }
                    .associateBy { it.id }
                val toUpsert = remoteIncomes.filter { remote ->
                    val local = localMap[remote.id]
                    local == null || remote.updatedAt > local.updatedAt
                }
                if (toUpsert.isNotEmpty()) db.incomeDao().insertAll(toUpsert)
            }
            if (remoteBudgets.isNotEmpty()) {
                val localMap = remoteBudgets.map { it.id }.chunked(400)
                    .flatMap { db.budgetDao().getByIds(it) }
                    .associateBy { it.id }
                val toUpsert = remoteBudgets.filter { remote ->
                    val local = localMap[remote.id]
                    local == null || remote.updatedAt > local.updatedAt
                }
                if (toUpsert.isNotEmpty()) db.budgetDao().insertAll(toUpsert)
            }
            if (remoteMembers.isNotEmpty()) {
                val localMap = remoteMembers.map { it.id }.chunked(400)
                    .flatMap { db.familyMemberDao().getByIds(it) }
                    .associateBy { it.id }
                val toUpsert = remoteMembers.filter { remote ->
                    val local = localMap[remote.id]
                    local == null || remote.updatedAt > local.updatedAt
                }
                if (toUpsert.isNotEmpty()) db.familyMemberDao().insertAll(toUpsert)
            }
            if (remoteCustomCategories.isNotEmpty()) {
                val localMap = remoteCustomCategories.map { it.id }.chunked(400)
                    .flatMap { db.customCategoryDao().getByIds(it) }
                    .associateBy { it.id }
                val toUpsert = remoteCustomCategories.filter { remote ->
                    val local = localMap[remote.id]
                    local == null || remote.updatedAt > local.updatedAt
                }
                if (toUpsert.isNotEmpty()) db.customCategoryDao().insertAll(toUpsert)
            }
        }
        prefs.setLastPull(uid, newest)
    }

    // ---- Phone -> cloud (batched markClean inside transactions) ----
    private suspend fun push(uid: String) {
        db.expenseDao().getDirty().chunked(400).forEach { chunk ->
            val batch = firestore.batch()
            chunk.forEach { batch.set(col(uid, "expenses").document(it.id), it.toMap()) }
            batch.commit().await()
            db.withTransaction {
                chunk.groupBy { it.updatedAt }.forEach { (ts, items) ->
                    db.expenseDao().markCleanByIds(items.map { it.id }, ts)
                }
            }
        }
        db.incomeDao().getDirty().chunked(400).forEach { chunk ->
            val batch = firestore.batch()
            chunk.forEach { batch.set(col(uid, "incomes").document(it.id), it.toMap()) }
            batch.commit().await()
            db.withTransaction {
                chunk.groupBy { it.updatedAt }.forEach { (ts, items) ->
                    db.incomeDao().markCleanByIds(items.map { it.id }, ts)
                }
            }
        }
        db.budgetDao().getDirty().chunked(400).forEach { chunk ->
            val batch = firestore.batch()
            chunk.forEach { batch.set(col(uid, "budgets").document(it.id), it.toMap()) }
            batch.commit().await()
            db.withTransaction {
                chunk.groupBy { it.updatedAt }.forEach { (ts, items) ->
                    db.budgetDao().markCleanByIds(items.map { it.id }, ts)
                }
            }
        }
        db.familyMemberDao().getDirty().chunked(400).forEach { chunk ->
            val batch = firestore.batch()
            chunk.forEach { batch.set(col(uid, "family_members").document(it.id), it.toMap()) }
            batch.commit().await()
            db.withTransaction {
                chunk.groupBy { it.updatedAt }.forEach { (ts, items) ->
                    db.familyMemberDao().markCleanByIds(items.map { it.id }, ts)
                }
            }
        }
        db.customCategoryDao().getDirty().chunked(400).forEach { chunk ->
            val batch = firestore.batch()
            chunk.forEach { batch.set(col(uid, "custom_categories").document(it.id), it.toMap()) }
            batch.commit().await()
            db.withTransaction {
                chunk.groupBy { it.updatedAt }.forEach { (ts, items) ->
                    db.customCategoryDao().markCleanByIds(items.map { it.id }, ts)
                }
            }
        }
    }

    // Publishes user's email index so linked family members can resolve UID and name
    suspend fun syncUserDirectory(uid: String) {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        val email = user.email?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (email.isBlank()) return

        val profile = prefs.profile.first()
        val displayName = profile?.name?.takeIf { it.isNotBlank() }
            ?: user.displayName?.takeIf { it.isNotBlank() }
            ?: email.substringBefore('@')

        val activeMembers = db.familyMemberDao().getAllFamilyMembers().first()
        val familyEmails = activeMembers
            .filter { it.status == FamilyMember.STATUS_APPROVED }
            .mapNotNull { it.email.trim().lowercase(Locale.ROOT).takeIf { e -> e.isNotBlank() } }
            .distinct()

        try {
            withTimeout(15_000) {
                coroutineScope {
                    val userWrite = async {
                        firestore.collection("users").document(uid)
                            .set(
                                hashMapOf(
                                    "uid" to uid,
                                    "email" to email,
                                    "name" to displayName,
                                    "familyEmails" to familyEmails,
                                    "serverUpdatedAt" to FieldValue.serverTimestamp()
                                ),
                                SetOptions.merge()
                            )
                            .await()
                    }
                    val indexWrite = async {
                        firestore.collection("user_index").document(email)
                            .set(
                                hashMapOf(
                                    "uid" to uid,
                                    "email" to email,
                                    "name" to displayName,
                                    "serverUpdatedAt" to FieldValue.serverTimestamp()
                                ),
                                SetOptions.merge()
                            )
                            .await()
                    }
                    userWrite.await()
                    indexWrite.await()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "User directory sync skipped", e)
        }
    }

    // Real-time stream of family link requests involving the signed-in user
    fun observeFamilyLinks(uid: String): Flow<List<FamilyLinkRequest>> = callbackFlow {
        val registration = firestore.collection("family_links")
            .whereArrayContains("participants", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.w(TAG, "Family links listener error", error)
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { it.toFamilyLinkRequest() }.orEmpty()
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    // Applies incoming/approved/declined link state to Room and sends approval notifications
    suspend fun processFamilyLinksSnapshot(uid: String, links: List<FamilyLinkRequest>) {
        for (link in links) {
            when (link.status) {
                STATUS_PENDING -> {
                    if (link.targetUid == uid) {
                        val notifyKey = "${link.linkId}_${link.updatedAt}"
                        if (!prefs.hasNotifiedFamilyRequest(notifyKey)) {
                            ReminderManager.sendFamilyRequestNotification(
                                context = appContext,
                                requesterName = link.requesterName,
                                requesterEmail = link.requesterEmail,
                                linkId = link.linkId
                            )
                            prefs.markFamilyRequestNotified(notifyKey)
                        }
                    } else if (link.requesterUid == uid) {
                        upsertMemberFromLink(
                            linkId = link.linkId,
                            name = link.targetName,
                            email = link.targetEmail,
                            linkedUid = link.targetUid,
                            defaultRelationship = link.requesterRelationship,
                            status = FamilyMember.STATUS_PENDING
                        )
                    }
                }

                STATUS_APPROVED -> {
                    val isRequester = link.requesterUid == uid
                    val otherUid = if (isRequester) link.targetUid else link.requesterUid
                    val otherEmail = if (isRequester) link.targetEmail else link.requesterEmail
                    val otherName = if (isRequester) link.targetName else link.requesterName
                    val defaultRel = if (isRequester) link.requesterRelationship else link.targetRelationship
                    upsertMemberFromLink(
                        linkId = link.linkId,
                        name = otherName,
                        email = otherEmail,
                        linkedUid = otherUid,
                        defaultRelationship = defaultRel,
                        status = FamilyMember.STATUS_APPROVED
                    )
                }

                STATUS_DECLINED -> {
                    val existing = db.familyMemberDao().getByLinkId(link.linkId)
                    if (existing != null && !existing.deleted) {
                        db.familyMemberDao().update(
                            existing.copy(
                                deleted = true,
                                updatedAt = System.currentTimeMillis(),
                                dirty = true
                            )
                        )
                    }
                }
            }
        }
    }

    private suspend fun upsertMemberFromLink(
        linkId: String,
        name: String,
        email: String,
        linkedUid: String,
        defaultRelationship: String,
        status: String
    ) {
        val existing = db.familyMemberDao().getByLinkId(linkId)
            ?: db.familyMemberDao().getByEmail(email)
        val now = System.currentTimeMillis()
        if (existing == null) {
            db.familyMemberDao().insert(
                FamilyMember(
                    name = name,
                    relationship = defaultRelationship,
                    email = email,
                    linkedUid = linkedUid,
                    status = status,
                    linkId = linkId,
                    updatedAt = now,
                    deleted = false,
                    dirty = true
                )
            )
        } else if (
            existing.deleted ||
            existing.status != status ||
            existing.name != name ||
            existing.linkedUid != linkedUid ||
            existing.linkId != linkId
        ) {
            db.familyMemberDao().update(
                existing.copy(
                    name = name,
                    email = email.ifBlank { existing.email },
                    linkedUid = linkedUid,
                    status = status,
                    linkId = linkId,
                    deleted = false,
                    updatedAt = now,
                    dirty = true
                )
            )
        }
    }

    // Looks up the family member's name from user_index using their email and creates a pending approval request
    suspend fun sendFamilyRequest(rawEmail: String, relationship: String): AddFamilyMemberResult {
        val user = FirebaseAuth.getInstance().currentUser
            ?: return AddFamilyMemberResult.Error(
                "Connect your Google account in Settings to add family members."
            )

        val targetEmail = rawEmail.trim().lowercase(Locale.ROOT)
        if (!Patterns.EMAIL_ADDRESS.matcher(targetEmail).matches()) {
            return AddFamilyMemberResult.Error("Enter a valid email address.")
        }

        val myEmail = user.email?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (targetEmail == myEmail) {
            return AddFamilyMemberResult.Error("You can't add your own email.")
        }

        return try {
            withTimeout(20_000) {
                syncUserDirectory(user.uid)

                val indexDoc = firestore.collection("user_index")
                    .document(targetEmail)
                    .get(Source.SERVER)
                    .await()

                if (!indexDoc.exists()) {
                    return@withTimeout AddFamilyMemberResult.Error(
                        "No SpendWit account found for $targetEmail. Ask them to sign in or connect Google in Settings first."
                    )
                }

                val targetUid = indexDoc.getString("uid").orEmpty()
                if (targetUid.isBlank()) {
                    return@withTimeout AddFamilyMemberResult.Error(
                        "Couldn't find a SpendWit account for $targetEmail."
                    )
                }
                if (targetUid == user.uid) {
                    return@withTimeout AddFamilyMemberResult.Error("You can't add your own account.")
                }

                val targetName = indexDoc.getString("name")?.takeIf { it.isNotBlank() }
                    ?: targetEmail.substringBefore('@')

                val profile = prefs.profile.first()
                val myName = profile?.name?.takeIf { it.isNotBlank() }
                    ?: user.displayName?.takeIf { it.isNotBlank() }
                    ?: myEmail.substringBefore('@')

                val linkId = pairLinkId(user.uid, targetUid)
                val existingDoc = firestore.collection("family_links")
                    .document(linkId)
                    .get(Source.SERVER)
                    .await()

                if (existingDoc.exists()) {
                    val existingStatus = existingDoc.getString("status").orEmpty()
                    if (existingStatus == STATUS_APPROVED) {
                        upsertMemberFromLink(
                            linkId = linkId,
                            name = targetName,
                            email = targetEmail,
                            linkedUid = targetUid,
                            defaultRelationship = relationship,
                            status = FamilyMember.STATUS_APPROVED
                        )
                        return@withTimeout AddFamilyMemberResult.Success
                    }
                    if (existingStatus == STATUS_PENDING && existingDoc.getString("requesterUid") == user.uid) {
                        return@withTimeout AddFamilyMemberResult.Error(
                            "An approval request has already been sent to $targetName."
                        )
                    }
                    // If the other person already sent us a pending request, auto-approve it!
                    if (existingStatus == STATUS_PENDING && existingDoc.getString("targetUid") == user.uid) {
                        val incoming = existingDoc.toFamilyLinkRequest()
                        if (incoming != null) {
                            val err = approveFamilyRequest(incoming, overrideRelationship = relationship)
                            return@withTimeout if (err == null) {
                                AddFamilyMemberResult.Success
                            } else {
                                AddFamilyMemberResult.Error(err)
                            }
                        }
                    }
                }

                val now = System.currentTimeMillis()
                val payload = hashMapOf(
                    "participants" to listOf(user.uid, targetUid),
                    "requesterUid" to user.uid,
                    "requesterEmail" to myEmail,
                    "requesterName" to myName,
                    "requesterRelationship" to relationship,
                    "targetUid" to targetUid,
                    "targetEmail" to targetEmail,
                    "targetName" to targetName,
                    "targetRelationship" to inverseRelationship(relationship),
                    "status" to STATUS_PENDING,
                    "updatedAt" to now,
                    "serverUpdatedAt" to FieldValue.serverTimestamp()
                )

                firestore.collection("family_links")
                    .document(linkId)
                    .set(payload)
                    .await()

                upsertMemberFromLink(
                    linkId = linkId,
                    name = targetName,
                    email = targetEmail,
                    linkedUid = targetUid,
                    defaultRelationship = relationship,
                    status = FamilyMember.STATUS_PENDING
                )

                AddFamilyMemberResult.Success
            }
        } catch (e: TimeoutCancellationException) {
            AddFamilyMemberResult.Error("Request timed out. Check your internet connection.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            AddFamilyMemberResult.Error(
                when (e.code) {
                    FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                        "Family sharing isn't enabled in Firestore rules yet."
                    FirebaseFirestoreException.Code.UNAVAILABLE ->
                        "No internet connection."
                    else -> "Couldn't send request (${e.code})."
                }
            )
        } catch (e: Exception) {
            Log.w(TAG, "Send family request failed", e)
            AddFamilyMemberResult.Error("Couldn't add family member. Please try again.")
        }
    }

    suspend fun approveFamilyRequest(
        request: FamilyLinkRequest,
        overrideRelationship: String? = null
    ): String? {
        val user = FirebaseAuth.getInstance().currentUser ?: return "Not signed in."
        return try {
            withTimeout(20_000) {
                val now = System.currentTimeMillis()
                val rel = overrideRelationship ?: request.targetRelationship
                firestore.collection("family_links")
                    .document(request.linkId)
                    .update(
                        mapOf(
                            "status" to STATUS_APPROVED,
                            "targetRelationship" to rel,
                            "updatedAt" to now,
                            "serverUpdatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    .await()

                upsertMemberFromLink(
                    linkId = request.linkId,
                    name = request.requesterName,
                    email = request.requesterEmail,
                    linkedUid = request.requesterUid,
                    defaultRelationship = rel,
                    status = FamilyMember.STATUS_APPROVED
                )
                syncUserDirectory(user.uid)
                null
            }
        } catch (e: TimeoutCancellationException) {
            "Request timed out. Check your internet connection."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Approve family request failed", e)
            "Couldn't approve request. Check your internet connection."
        }
    }

    suspend fun declineFamilyRequest(request: FamilyLinkRequest): String? {
        return try {
            withTimeout(20_000) {
                firestore.collection("family_links")
                    .document(request.linkId)
                    .update(
                        mapOf(
                            "status" to STATUS_DECLINED,
                            "updatedAt" to System.currentTimeMillis(),
                            "serverUpdatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    .await()
                null
            }
        } catch (e: TimeoutCancellationException) {
            "Request timed out. Check your internet connection."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Decline family request failed", e)
            "Couldn't decline request. Check your internet connection."
        }
    }

    suspend fun removeFamilyMember(member: FamilyMember) {
        val now = System.currentTimeMillis()
        db.familyMemberDao().update(
            member.copy(deleted = true, updatedAt = now, dirty = true)
        )
        val user = FirebaseAuth.getInstance().currentUser ?: return
        val linkId = member.linkId.takeIf { it.isNotBlank() }
            ?: member.linkedUid.takeIf { it.isNotBlank() }?.let { pairLinkId(user.uid, it) }
            ?: return
        runCatching {
            withTimeout(15_000) {
                firestore.collection("family_links")
                    .document(linkId)
                    .update(
                        mapOf(
                            "status" to STATUS_DECLINED,
                            "updatedAt" to now,
                            "serverUpdatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    .await()
            }
        }
        syncUserDirectory(user.uid)
    }

    // Loads an approved family member's shared expenses, incomes, and budgets
    suspend fun loadFamilyMemberData(member: FamilyMember): FamilyMemberDataState {
        val user = FirebaseAuth.getInstance().currentUser
            ?: return FamilyMemberDataState.Info(
                title = "Google account required",
                message = "Connect your Google account in Settings to view your family members' shared expenses."
            )

        val targetEmail = member.email.trim().lowercase(Locale.ROOT)
        if (targetEmail.isBlank() && member.linkedUid.isBlank()) {
            return FamilyMemberDataState.Info(
                title = "Email missing",
                message = "Edit ${member.name} and add their SpendWit Google email ID to view shared expenses."
            )
        }

        return try {
            withTimeout(30_000) {
                var targetUid = member.linkedUid
                var resolvedName = member.name

                if (targetUid.isBlank()) {
                    val indexDoc = firestore.collection("user_index")
                        .document(targetEmail)
                        .get(Source.SERVER)
                        .await()
                    if (!indexDoc.exists()) {
                        return@withTimeout FamilyMemberDataState.Info(
                            title = "Account not found",
                            message = "No SpendWit account is linked to $targetEmail."
                        )
                    }
                    targetUid = indexDoc.getString("uid").orEmpty()
                    resolvedName = indexDoc.getString("name")?.takeIf { it.isNotBlank() } ?: member.name
                    if (targetUid.isNotBlank()) {
                        db.familyMemberDao().updateLinkedUid(member.id, targetUid)
                    }
                }

                if (targetUid.isBlank()) {
                    return@withTimeout FamilyMemberDataState.Info(
                        title = "Account not found",
                        message = "Couldn't resolve the account for $targetEmail."
                    )
                }

                val linkId = member.linkId.ifBlank { pairLinkId(user.uid, targetUid) }
                val linkDoc = firestore.collection("family_links")
                    .document(linkId)
                    .get(Source.SERVER)
                    .await()

                val linkStatus = linkDoc.getString("status").orEmpty()
                if (!linkDoc.exists() || linkStatus != STATUS_APPROVED) {
                    return@withTimeout FamilyMemberDataState.Info(
                        title = "Pending Approval",
                        message = "Waiting for $resolvedName ($targetEmail) to approve your family request."
                    )
                }

                // Refresh local member status & name if needed
                upsertMemberFromLink(
                    linkId = linkId,
                    name = resolvedName,
                    email = targetEmail,
                    linkedUid = targetUid,
                    defaultRelationship = member.relationship,
                    status = FamilyMember.STATUS_APPROVED
                )

                val (expenseDocs, incomeDocs, budgetDocs) = coroutineScope {
                    val expDeferred = async {
                        col(targetUid, "expenses").whereEqualTo("deleted", false).get(Source.SERVER).await()
                    }
                    val incDeferred = async {
                        col(targetUid, "incomes").whereEqualTo("deleted", false).get(Source.SERVER).await()
                    }
                    val budDeferred = async {
                        col(targetUid, "budgets").whereEqualTo("deleted", false).get(Source.SERVER).await()
                    }
                    Triple(expDeferred.await(), incDeferred.await(), budDeferred.await())
                }

                val expenses = expenseDocs.documents.mapNotNull { it.toExpense() }
                    .filter { !it.deleted }
                    .sortedByDescending { it.dateMillis }
                val incomes = incomeDocs.documents.mapNotNull { it.toIncome() }
                    .filter { !it.deleted }
                    .sortedByDescending { it.dateMillis }
                val budgets = budgetDocs.documents.mapNotNull { it.toBudget() }
                    .filter { !it.deleted }

                FamilyMemberDataState.Ready(
                    expenses = expenses,
                    incomes = incomes,
                    budgets = budgets,
                    resolvedName = resolvedName
                )
            }
        } catch (e: TimeoutCancellationException) {
            FamilyMemberDataState.Info(
                title = "Request timed out",
                message = "Couldn't reach the server. Check your internet connection and try again."
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            when (e.code) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                    FamilyMemberDataState.Info(
                        title = "Waiting for Approval",
                        message = "${member.name} hasn't approved your family request yet, or Firestore rules need updating."
                    )
                FirebaseFirestoreException.Code.UNAVAILABLE ->
                    FamilyMemberDataState.Info(
                        title = "No internet connection",
                        message = "Connect to the internet and tap Retry to view ${member.name}'s expenses."
                    )
                else ->
                    FamilyMemberDataState.Info(
                        title = "Couldn't load data",
                        message = "Failed to load ${member.name}'s data (${e.code})."
                    )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Loading family member data failed", e)
            FamilyMemberDataState.Info(
                title = "Couldn't load data",
                message = "Something went wrong while loading ${member.name}'s expenses."
            )
        }
    }

    // Loads and combines expenses & incomes from all approved family members for Family Insights
    suspend fun loadAllFamilyInsightsData(members: List<FamilyMember>): FamilyInsightsDataState {
        val user = FirebaseAuth.getInstance().currentUser
            ?: return FamilyInsightsDataState.Info(
                title = "Google account required",
                message = "Connect your Google account in Settings to view family insights."
            )

        val approvedMembers = members.filter {
            !it.deleted && it.status == FamilyMember.STATUS_APPROVED
        }
        if (approvedMembers.isEmpty()) {
            return FamilyInsightsDataState.Info(
                title = "No approved family members",
                message = "Add a family member and wait for approval in Family to see combined insights."
            )
        }

        return try {
            withTimeout(30_000) {
                var sawUnavailable = false
                var sawPermissionDenied = false

                val payloads = coroutineScope {
                    approvedMembers.map { member ->
                        async {
                            try {
                                val targetEmail = member.email.trim().lowercase(Locale.ROOT)
                                var targetUid = member.linkedUid
                                var resolvedName = member.name

                                if (targetUid.isBlank() && targetEmail.isNotBlank()) {
                                    val indexDoc = firestore.collection("user_index")
                                        .document(targetEmail)
                                        .get(Source.SERVER)
                                        .await()
                                    if (indexDoc.exists()) {
                                        targetUid = indexDoc.getString("uid").orEmpty()
                                        resolvedName = indexDoc.getString("name")
                                            ?.takeIf { it.isNotBlank() } ?: member.name
                                        if (targetUid.isNotBlank()) {
                                            db.familyMemberDao().updateLinkedUid(member.id, targetUid)
                                        }
                                    }
                                }

                                if (targetUid.isBlank() || targetUid == user.uid) {
                                    return@async null
                                }

                                val linkId = member.linkId.ifBlank { pairLinkId(user.uid, targetUid) }
                                val linkDoc = firestore.collection("family_links")
                                    .document(linkId)
                                    .get(Source.SERVER)
                                    .await()

                                if (!linkDoc.exists() || linkDoc.getString("status") != STATUS_APPROVED) {
                                    return@async null
                                }

                                upsertMemberFromLink(
                                    linkId = linkId,
                                    name = resolvedName,
                                    email = targetEmail,
                                    linkedUid = targetUid,
                                    defaultRelationship = member.relationship,
                                    status = FamilyMember.STATUS_APPROVED
                                )

                                val (expenseDocs, incomeDocs) = coroutineScope {
                                    val expDeferred = async {
                                        col(targetUid, "expenses").whereEqualTo("deleted", false).get(Source.SERVER).await()
                                    }
                                    val incDeferred = async {
                                        col(targetUid, "incomes").whereEqualTo("deleted", false).get(Source.SERVER).await()
                                    }
                                    expDeferred.await() to incDeferred.await()
                                }

                                val expenses = expenseDocs.documents.mapNotNull { it.toExpense() }
                                val incomes = incomeDocs.documents.mapNotNull { it.toIncome() }

                                MemberInsightPayload(
                                    uid = targetUid,
                                    name = resolvedName,
                                    expenses = expenses,
                                    incomes = incomes
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: FirebaseFirestoreException) {
                                when (e.code) {
                                    FirebaseFirestoreException.Code.UNAVAILABLE -> sawUnavailable = true
                                    FirebaseFirestoreException.Code.PERMISSION_DENIED -> sawPermissionDenied = true
                                    else -> Log.w(TAG, "Failed loading insights for ${member.name}", e)
                                }
                                null
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed loading insights for ${member.name}", e)
                                null
                            }
                        }
                    }.awaitAll().filterNotNull()
                }

                if (payloads.isEmpty()) {
                    return@withTimeout when {
                        sawUnavailable -> FamilyInsightsDataState.Info(
                            title = "No internet connection",
                            message = "Connect to the internet and tap Refresh to view family insights."
                        )
                        sawPermissionDenied -> FamilyInsightsDataState.Info(
                            title = "Waiting for Approval",
                            message = "Your family members haven't approved sharing yet, or Firestore rules need updating."
                        )
                        else -> FamilyInsightsDataState.Info(
                            title = "No approved family members",
                            message = "Add a family member and wait for approval in Family to see combined insights."
                        )
                    }
                }

                val (expenses, incomes, names) = mergeFamilyInsightsPayloads(
                    payloads = payloads,
                    excludeUid = user.uid
                )

                FamilyInsightsDataState.Ready(
                    expenses = expenses,
                    incomes = incomes,
                    memberNames = names
                )
            }
        } catch (e: TimeoutCancellationException) {
            FamilyInsightsDataState.Info(
                title = "Request timed out",
                message = "Couldn't reach the server. Check your internet connection and try again."
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            when (e.code) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                    FamilyInsightsDataState.Info(
                        title = "Waiting for Approval",
                        message = "Your family members haven't approved sharing yet, or Firestore rules need updating."
                    )
                FirebaseFirestoreException.Code.UNAVAILABLE ->
                    FamilyInsightsDataState.Info(
                        title = "No internet connection",
                        message = "Connect to the internet and tap Refresh to view family insights."
                    )
                else ->
                    FamilyInsightsDataState.Info(
                        title = "Couldn't load family insights",
                        message = "Failed to load family insights (${e.code})."
                    )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Loading family insights failed", e)
            FamilyInsightsDataState.Info(
                title = "Couldn't load family insights",
                message = "Something went wrong while loading family insights."
            )
        }
    }

    private fun friendlyMessage(e: Exception): String =
        if (e is FirebaseFirestoreException) {
            when (e.code) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                    "Backup isn't allowed. Check the Firestore rules."
                FirebaseFirestoreException.Code.UNAVAILABLE -> "No internet connection."
                else -> "Backup failed (${e.code})."
            }
        } else "Backup failed."

    companion object {
        private const val TAG = "SpendWitSync"
        const val STATUS_PENDING = "PENDING"
        const val STATUS_APPROVED = "APPROVED"
        const val STATUS_DECLINED = "DECLINED"

        fun pairLinkId(uidA: String, uidB: String): String =
            if (uidA < uidB) "${uidA}_${uidB}" else "${uidB}_${uidA}"

        fun inverseRelationship(relationship: String): String = when (relationship) {
            "Parent" -> "Child"
            "Child" -> "Parent"
            "Grandparent" -> "Grandchild"
            "Grandchild" -> "Grandparent"
            "Spouse" -> "Spouse"
            "Partner" -> "Partner"
            "Sibling" -> "Sibling"
            else -> "Other"
        }
    }
}

// ---- Conversions between phone entries and Firestore documents ----

private fun DocumentSnapshot.serverMillis(): Long =
    getTimestamp("serverUpdatedAt")?.toDate()?.time ?: 0L

private fun Expense.toMap() = hashMapOf<String, Any?>(
    "name" to name,
    "category" to category,
    "amountCents" to amountCents,
    "note" to note,
    "dateMillis" to dateMillis,
    "isRecurring" to isRecurring,
    "recurringStartDateMillis" to recurringStartDateMillis,
    "recurringEndDateMillis" to recurringEndDateMillis,
    "recurringDays" to recurringDays,
    "updatedAt" to updatedAt,
    "deleted" to deleted,
    "serverUpdatedAt" to FieldValue.serverTimestamp()
)

private fun Income.toMap() = hashMapOf<String, Any?>(
    "name" to name,
    "category" to category,
    "amountCents" to amountCents,
    "note" to note,
    "dateMillis" to dateMillis,
    "isRecurring" to isRecurring,
    "recurringStartDateMillis" to recurringStartDateMillis,
    "recurringEndDateMillis" to recurringEndDateMillis,
    "updatedAt" to updatedAt,
    "deleted" to deleted,
    "serverUpdatedAt" to FieldValue.serverTimestamp()
)

private fun Budget.toMap() = hashMapOf<String, Any?>(
    "category" to category,
    "limitCents" to limitCents,
    "monthStartMillis" to monthStartMillis,
    "isRecurring" to isRecurring,
    "recurringStartDateMillis" to recurringStartDateMillis,
    "recurringEndDateMillis" to recurringEndDateMillis,
    "lastNotifiedThreshold" to lastNotifiedThreshold,
    "updatedAt" to updatedAt,
    "deleted" to deleted,
    "serverUpdatedAt" to FieldValue.serverTimestamp()
)

private fun DocumentSnapshot.toExpense(): Expense? {
    return try {
        Expense(
            id = id,
            name = getString("name") ?: return null,
            category = getString("category") ?: return null,
            amountCents = getLong("amountCents") ?: return null,
            note = getString("note") ?: "",
            dateMillis = getLong("dateMillis") ?: return null,
            isRecurring = getBoolean("isRecurring") ?: false,
            recurringStartDateMillis = getLong("recurringStartDateMillis"),
            recurringEndDateMillis = getLong("recurringEndDateMillis"),
            recurringDays = getString("recurringDays") ?: "",
            updatedAt = getLong("updatedAt") ?: return null,
            deleted = getBoolean("deleted") ?: false,
            dirty = false // it came from the cloud, so nothing to upload
        )
    } catch (e: Exception) {
        null
    }
}

private fun DocumentSnapshot.toIncome(): Income? {
    return try {
        Income(
            id = id,
            name = getString("name") ?: return null,
            category = getString("category") ?: return null,
            amountCents = getLong("amountCents") ?: return null,
            note = getString("note") ?: "",
            dateMillis = getLong("dateMillis") ?: return null,
            isRecurring = getBoolean("isRecurring") ?: false,
            recurringStartDateMillis = getLong("recurringStartDateMillis"),
            recurringEndDateMillis = getLong("recurringEndDateMillis"),
            updatedAt = getLong("updatedAt") ?: return null,
            deleted = getBoolean("deleted") ?: false,
            dirty = false
        )
    } catch (e: Exception) {
        null
    }
}

private fun DocumentSnapshot.toBudget(): Budget? {
    return try {
        Budget(
            id = id,
            category = getString("category") ?: return null,
            limitCents = getLong("limitCents") ?: return null,
            monthStartMillis = getLong("monthStartMillis") ?: return null,
            isRecurring = getBoolean("isRecurring") ?: false,
            recurringStartDateMillis = getLong("recurringStartDateMillis"),
            recurringEndDateMillis = getLong("recurringEndDateMillis"),
            lastNotifiedThreshold = getLong("lastNotifiedThreshold")?.toInt() ?: 0,
            updatedAt = getLong("updatedAt") ?: return null,
            deleted = getBoolean("deleted") ?: false,
            dirty = false
        )
    } catch (e: Exception) {
        null
    }
}

private fun FamilyMember.toMap() = hashMapOf<String, Any>(
    "name" to name,
    "relationship" to relationship,
    "email" to email.trim().lowercase(Locale.ROOT),
    "note" to note,
    "linkedUid" to linkedUid,
    "status" to status,
    "linkId" to linkId,
    "updatedAt" to updatedAt,
    "deleted" to deleted,
    "serverUpdatedAt" to FieldValue.serverTimestamp()
)

private fun DocumentSnapshot.toFamilyMember(): FamilyMember? {
    return try {
        FamilyMember(
            id = id,
            name = getString("name") ?: return null,
            relationship = getString("relationship") ?: return null,
            email = getString("email")?.trim()?.lowercase(Locale.ROOT) ?: "",
            note = getString("note") ?: "",
            linkedUid = getString("linkedUid") ?: "",
            status = getString("status") ?: FamilyMember.STATUS_PENDING,
            linkId = getString("linkId") ?: "",
            updatedAt = getLong("updatedAt") ?: return null,
            deleted = getBoolean("deleted") ?: false,
            dirty = false
        )
    } catch (e: Exception) {
        null
    }
}

private fun DocumentSnapshot.toFamilyLinkRequest(): FamilyLinkRequest? {
    return try {
        FamilyLinkRequest(
            linkId = id,
            requesterUid = getString("requesterUid") ?: return null,
            requesterEmail = getString("requesterEmail") ?: return null,
            requesterName = getString("requesterName") ?: return null,
            requesterRelationship = getString("requesterRelationship") ?: "Other",
            targetUid = getString("targetUid") ?: return null,
            targetEmail = getString("targetEmail") ?: return null,
            targetName = getString("targetName") ?: return null,
            targetRelationship = getString("targetRelationship") ?: "Other",
            status = getString("status") ?: return null,
            updatedAt = getLong("updatedAt") ?: 0L
        )
    } catch (e: Exception) {
        null
    }
}

private fun CustomCategory.toMap() = hashMapOf<String, Any>(
    "name" to name,
    "type" to type,
    "updatedAt" to updatedAt,
    "deleted" to deleted,
    "serverUpdatedAt" to FieldValue.serverTimestamp()
)

private fun DocumentSnapshot.toCustomCategory(): CustomCategory? {
    return try {
        CustomCategory(
            id = id,
            name = getString("name") ?: return null,
            type = getString("type") ?: return null,
            updatedAt = getLong("updatedAt") ?: return null,
            deleted = getBoolean("deleted") ?: false,
            dirty = false
        )
    } catch (e: Exception) {
        null
    }
}
