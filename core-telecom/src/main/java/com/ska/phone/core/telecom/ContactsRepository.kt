package com.ska.phone.core.telecom

import android.Manifest
import android.accounts.AccountManager
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ContactsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val simManager: SimManager
) {
    fun hasReadContacts(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasWriteContacts(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun getAvailableStorageTargets(): List<ContactStorageTarget> = withContext(Dispatchers.IO) {
        val targets = mutableListOf<ContactStorageTarget>()
        targets.add(ContactStorageTarget.DevicePhone)

        val simSlots = simManager.getActiveSimSlots()
        val simAccounts = discoverSimRawAccounts()
        simSlots.forEach { slot ->
            val matchingAccount = simAccounts.firstOrNull {
                it.first.contains("${slot.slotIndex + 1}") ||
                    it.first.contains("sim", ignoreCase = true) ||
                    it.second.contains("sim", ignoreCase = true)
            }
            targets.add(
                ContactStorageTarget.SimCard(
                    subscriptionId = slot.subscriptionId,
                    slotIndex = slot.slotIndex,
                    carrierName = slot.carrierName,
                    accountName = matchingAccount?.first,
                    accountType = matchingAccount?.second
                )
            )
        }

        val googleAccounts = mutableSetOf<String>()
        try {
            val accountManager = AccountManager.get(context)
            accountManager.getAccountsByType("com.google").forEach { account ->
                if (account.name.isNotBlank()) {
                    googleAccounts.add(account.name)
                }
            }
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }

        if (hasReadContacts()) {
            try {
                context.contentResolver.query(
                    ContactsContract.RawContacts.CONTENT_URI,
                    arrayOf(
                        ContactsContract.RawContacts.ACCOUNT_NAME,
                        ContactsContract.RawContacts.ACCOUNT_TYPE
                    ),
                    "${ContactsContract.RawContacts.ACCOUNT_TYPE} = ?",
                    arrayOf("com.google"),
                    null
                )?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_NAME)
                    while (cursor.moveToNext()) {
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                        if (name.isNotBlank()) {
                            googleAccounts.add(name)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        googleAccounts.sorted().forEach { email ->
            targets.add(ContactStorageTarget.GoogleAccount(accountName = email))
        }

        targets.add(ContactStorageTarget.VoipVirtual)
        targets
    }

    private fun discoverSimRawAccounts(): List<Pair<String, String>> {
        if (!hasReadContacts()) return emptyList()
        val found = mutableSetOf<Pair<String, String>>()
        try {
            context.contentResolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(
                    ContactsContract.RawContacts.ACCOUNT_NAME,
                    ContactsContract.RawContacts.ACCOUNT_TYPE
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_NAME)
                val typeIdx = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_TYPE)
                while (cursor.moveToNext()) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val type = if (typeIdx >= 0) cursor.getString(typeIdx).orEmpty() else ""
                    if (type.contains("sim", ignoreCase = true) || type.contains("icc", ignoreCase = true) || type.contains("usim", ignoreCase = true)) {
                        found.add(name to type)
                    }
                }
            }
        } catch (_: Exception) {
        }
        return found.toList()
    }

    suspend fun getDeviceContacts(): List<DeviceContact> = withContext(Dispatchers.IO) {
        if (!hasReadContacts()) {
            return@withContext emptyList()
        }
        val simSlots = simManager.getActiveSimSlots()
        val rawInfoMap = mutableMapOf<String, Triple<String, String?, String?>>()
        try {
            context.contentResolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(
                    ContactsContract.RawContacts._ID,
                    ContactsContract.RawContacts.CONTACT_ID,
                    ContactsContract.RawContacts.ACCOUNT_NAME,
                    ContactsContract.RawContacts.ACCOUNT_TYPE
                ),
                "${ContactsContract.RawContacts.DELETED} = 0",
                null,
                null
            )?.use { cursor ->
                val rawIdx = cursor.getColumnIndex(ContactsContract.RawContacts._ID)
                val cidIdx = cursor.getColumnIndex(ContactsContract.RawContacts.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_NAME)
                val typeIdx = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_TYPE)
                while (cursor.moveToNext()) {
                    val cid = if (cidIdx >= 0) cursor.getString(cidIdx).orEmpty() else ""
                    val rid = if (rawIdx >= 0) cursor.getString(rawIdx).orEmpty() else ""
                    val accName = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    val accType = if (typeIdx >= 0) cursor.getString(typeIdx) else null
                    if (cid.isNotBlank() && !rawInfoMap.containsKey(cid)) {
                        rawInfoMap[cid] = Triple(rid, accName, accType)
                    }
                }
            }
        } catch (_: Exception) {
        }

        val emailMap = mutableMapOf<String, String>()
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Email.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Email.ADDRESS
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val cidIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Email.CONTACT_ID)
                val emailIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Email.ADDRESS)
                while (cursor.moveToNext()) {
                    val cid = if (cidIdx >= 0) cursor.getString(cidIdx).orEmpty() else ""
                    val email = if (emailIdx >= 0) cursor.getString(emailIdx).orEmpty() else ""
                    if (cid.isNotBlank() && email.isNotBlank() && !emailMap.containsKey(cid)) {
                        emailMap[cid] = email
                    }
                }
            }
        } catch (_: Exception) {
        }

        val noteMap = mutableMapOf<String, String>()
        try {
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(
                    ContactsContract.Data.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Note.NOTE
                ),
                "${ContactsContract.Data.MIMETYPE} = ?",
                arrayOf(ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE),
                null
            )?.use { cursor ->
                val cidIdx = cursor.getColumnIndex(ContactsContract.Data.CONTACT_ID)
                val noteIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Note.NOTE)
                while (cursor.moveToNext()) {
                    val cid = if (cidIdx >= 0) cursor.getString(cidIdx).orEmpty() else ""
                    val note = if (noteIdx >= 0) cursor.getString(noteIdx).orEmpty() else ""
                    if (cid.isNotBlank() && note.isNotBlank() && !noteMap.containsKey(cid)) {
                        noteMap[cid] = note
                    }
                }
            }
        } catch (_: Exception) {
        }

        val contactsMap = linkedMapOf<String, DeviceContact>()
        val numbersMap = mutableMapOf<String, MutableList<LabeledPhoneNumber>>()

        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.TYPE,
                    ContactsContract.CommonDataKinds.Phone.LABEL,
                    ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI,
                    ContactsContract.CommonDataKinds.Phone.PHOTO_URI,
                    ContactsContract.CommonDataKinds.Phone.STARRED
                ),
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val cidIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val typeIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
                val labelIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LABEL)
                val thumbIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI)
                val photoIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.PHOTO_URI)
                val starredIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.STARRED)

                while (cursor.moveToNext()) {
                    val cid = if (cidIdx >= 0) cursor.getString(cidIdx).orEmpty() else continue
                    val displayName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val number = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else continue
                    val type = if (typeIdx >= 0) cursor.getInt(typeIdx) else ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                    val customLabel = if (labelIdx >= 0) cursor.getString(labelIdx) else null
                    val thumbUri = if (thumbIdx >= 0) cursor.getString(thumbIdx)?.takeIf { it.isNotBlank() } else null
                    val fullPhotoUri = if (photoIdx >= 0) cursor.getString(photoIdx)?.takeIf { it.isNotBlank() } else null
                    val photoUri = thumbUri ?: fullPhotoUri
                    val isStarred = starredIdx >= 0 && cursor.getInt(starredIdx) == 1

                    val label = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                        context.resources,
                        type,
                        customLabel
                    ).toString().ifBlank { "Mobile" }

                    val list = numbersMap.getOrPut(cid) { mutableListOf() }
                    val normalizedNew = normalizePhoneNumber(number)
                    if (list.none { normalizePhoneNumber(it.number) == normalizedNew }) {
                        list.add(LabeledPhoneNumber(number = number, label = label))
                    }

                    val existingContact = contactsMap[cid]
                    if (existingContact == null) {
                        val rawInfo = rawInfoMap[cid]
                        val storageTarget = resolveStorageTarget(
                            rawInfo?.second,
                            rawInfo?.third,
                            simSlots
                        )
                        val nameParts = displayName.trim().split(" ", limit = 2)
                        contactsMap[cid] = DeviceContact(
                            id = cid,
                            rawContactId = rawInfo?.first,
                            firstName = nameParts.getOrNull(0).orEmpty(),
                            lastName = nameParts.getOrNull(1).orEmpty(),
                            displayName = displayName.ifBlank { number },
                            numbers = emptyList(),
                            email = emailMap[cid].orEmpty(),
                            note = noteMap[cid].orEmpty(),
                            photoUri = photoUri,
                            storageTarget = storageTarget,
                            isFavorite = isStarred
                        )
                    } else if (existingContact.photoUri.isNullOrBlank() && !photoUri.isNullOrBlank()) {
                        contactsMap[cid] = existingContact.copy(
                            photoUri = photoUri,
                            isFavorite = existingContact.isFavorite || isStarred
                        )
                    } else if (isStarred && !existingContact.isFavorite) {
                        contactsMap[cid] = existingContact.copy(isFavorite = true)
                    }
                }
            }
        } catch (_: SecurityException) {
            return@withContext emptyList()
        } catch (_: Exception) {
            return@withContext emptyList()
        }

        contactsMap.values.map { contact ->
            contact.copy(numbers = numbersMap[contact.id].orEmpty())
        }.sortedBy { it.displayName.lowercase() }
    }

    private fun resolveStorageTarget(
        accountName: String?,
        accountType: String?,
        simSlots: List<SimSlotInfo>
    ): ContactStorageTarget {
        if (accountType.isNullOrBlank()) {
            return ContactStorageTarget.DevicePhone
        }
        if (accountType == "com.google" && !accountName.isNullOrBlank()) {
            return ContactStorageTarget.GoogleAccount(accountName = accountName, accountType = accountType)
        }
        if (accountType.contains("sim", ignoreCase = true) ||
            accountType.contains("icc", ignoreCase = true) ||
            accountType.contains("usim", ignoreCase = true)
        ) {
            val slot = simSlots.firstOrNull { accountName.orEmpty().contains("${it.slotIndex + 1}") }
                ?: simSlots.firstOrNull()
            return ContactStorageTarget.SimCard(
                subscriptionId = slot?.subscriptionId ?: -1,
                slotIndex = slot?.slotIndex ?: 0,
                carrierName = slot?.carrierName.orEmpty().ifBlank { "SIM Card" },
                accountName = accountName,
                accountType = accountType
            )
        }
        return ContactStorageTarget.DevicePhone
    }

    suspend fun saveDeviceContact(request: ContactSaveRequest): Result<String> = withContext(Dispatchers.IO) {
        if (!hasWriteContacts()) {
            return@withContext Result.failure(SecurityException("Write contacts permission is required."))
        }
        val cleanName = request.fullName.ifBlank { request.primaryNumber.trim() }
        if (request.primaryNumber.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Phone number is required."))
        }

        if (request.target is ContactStorageTarget.SimCard &&
            request.target.accountType.isNullOrBlank() &&
            request.existingRawContactId.isNullOrBlank()
        ) {
            val adnResult = insertIntoSimAdn(request.target.subscriptionId, cleanName, request.primaryNumber.trim())
            if (adnResult.isSuccess) {
                return@withContext adnResult
            }
            return@withContext Result.failure(
                IllegalStateException(
                    "SIM card storage is restricted by this device or carrier. Please choose Phone or a Google account."
                )
            )
        }

        if (!request.existingRawContactId.isNullOrBlank()) {
            return@withContext updateExistingContact(request, cleanName)
        }

        val (accountName, accountType) = when (val target = request.target) {
            is ContactStorageTarget.DevicePhone -> null to null
            is ContactStorageTarget.GoogleAccount -> target.accountName to target.accountType
            is ContactStorageTarget.SimCard -> target.accountName to target.accountType
            is ContactStorageTarget.VoipVirtual -> null to null
        }

        val ops = ArrayList<ContentProviderOperation>()
        val rawContactIndex = ops.size
        ops.add(
            ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, accountType)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, accountName)
                .withValue(ContactsContract.RawContacts.STARRED, if (request.isFavorite) 1 else 0)
                .build()
        )

        ops.add(
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactIndex)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, cleanName)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, request.firstName.trim())
                .withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, request.lastName.trim())
                .build()
        )

        ops.add(
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactIndex)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, request.primaryNumber.trim())
                .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, mapPhoneLabelToType(request.primaryLabel))
                .build()
        )

        if (request.secondaryNumber.isNotBlank()) {
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactIndex)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, request.secondaryNumber.trim())
                    .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, mapPhoneLabelToType(request.secondaryLabel))
                    .build()
            )
        }

        if (request.email.isNotBlank()) {
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactIndex)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, request.email.trim())
                    .withValue(ContactsContract.CommonDataKinds.Email.TYPE, ContactsContract.CommonDataKinds.Email.TYPE_HOME)
                    .build()
            )
        }

        if (request.note.isNotBlank()) {
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactIndex)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Note.NOTE, request.note.trim())
                    .build()
            )
        }

        if (request.photoBytes != null && request.photoBytes.isNotEmpty()) {
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactIndex)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Photo.PHOTO, request.photoBytes)
                    .build()
            )
        }

        return@withContext try {
            val results = context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            val createdUri = results.firstOrNull()?.uri
            val createdId = createdUri?.lastPathSegment.orEmpty()
            Result.success(createdId)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun updateExistingContact(request: ContactSaveRequest, cleanName: String): Result<String> {
        val rawId = request.existingRawContactId ?: return Result.failure(IllegalArgumentException("Missing raw contact id"))
        val ops = ArrayList<ContentProviderOperation>()
        ops.add(
            ContentProviderOperation.newUpdate(ContactsContract.RawContacts.CONTENT_URI)
                .withSelection("${ContactsContract.RawContacts._ID} = ?", arrayOf(rawId))
                .withValue(ContactsContract.RawContacts.STARRED, if (request.isFavorite) 1 else 0)
                .build()
        )
        ops.add(
            ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI)
                .withSelection(
                    "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} IN (?, ?, ?, ?)",
                    arrayOf(
                        rawId,
                        ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,
                        ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
                        ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE,
                        ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE
                    )
                )
                .build()
        )
        ops.add(
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawId.toLong())
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, cleanName)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, request.firstName.trim())
                .withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, request.lastName.trim())
                .build()
        )
        ops.add(
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawId.toLong())
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, request.primaryNumber.trim())
                .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, mapPhoneLabelToType(request.primaryLabel))
                .build()
        )
        if (request.secondaryNumber.isNotBlank()) {
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawId.toLong())
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, request.secondaryNumber.trim())
                    .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, mapPhoneLabelToType(request.secondaryLabel))
                    .build()
            )
        }
        if (request.email.isNotBlank()) {
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawId.toLong())
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, request.email.trim())
                    .withValue(ContactsContract.CommonDataKinds.Email.TYPE, ContactsContract.CommonDataKinds.Email.TYPE_HOME)
                    .build()
            )
        }
        if (request.note.isNotBlank()) {
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawId.toLong())
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Note.NOTE, request.note.trim())
                    .build()
            )
        }
        if (request.photoBytes != null && request.photoBytes.isNotEmpty()) {
            ops.add(
                ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI)
                    .withSelection(
                        "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                        arrayOf(rawId, ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)
                    )
                    .build()
            )
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawId.toLong())
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Photo.PHOTO, request.photoBytes)
                    .build()
            )
        }
        return try {
            context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            Result.success(request.existingContactId ?: rawId)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun insertIntoSimAdn(subscriptionId: Int, name: String, number: String): Result<String> {
        return try {
            val simUri = if (subscriptionId >= 0) {
                Uri.parse("content://icc/adn/subId/$subscriptionId")
            } else {
                Uri.parse("content://icc/adn")
            }
            val values = ContentValues().apply {
                put("tag", name.take(14))
                put("number", number)
            }
            val inserted = context.contentResolver.insert(simUri, values)
            if (inserted != null) {
                Result.success(inserted.toString())
            } else {
                Result.failure(IllegalStateException("SIM write returned null."))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun setContactStarred(contactId: String, starred: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!hasWriteContacts()) return@withContext false
        return@withContext try {
            val numericId = contactId.toLongOrNull() ?: return@withContext false
            val uri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, numericId)
            val values = ContentValues().apply {
                put(ContactsContract.Contacts.STARRED, if (starred) 1 else 0)
            }
            context.contentResolver.update(uri, values, null, null) > 0
        } catch (_: Exception) {
            false
        }
    }

    suspend fun deleteDeviceContact(contactId: String): Boolean = withContext(Dispatchers.IO) {
        if (!hasWriteContacts()) return@withContext false
        return@withContext try {
            val uri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId.toLong())
            context.contentResolver.delete(uri, null, null) > 0
        } catch (_: Exception) {
            false
        }
    }

    suspend fun getOwnProfilePhotoUri(): String? = withContext(Dispatchers.IO) {
        if (!hasReadContacts()) return@withContext null
        try {
            val projection = arrayOf(
                ContactsContract.Profile.PHOTO_URI,
                ContactsContract.Profile.PHOTO_THUMBNAIL_URI
            )
            context.contentResolver.query(
                ContactsContract.Profile.CONTENT_URI,
                projection,
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val photoIdx = cursor.getColumnIndex(ContactsContract.Profile.PHOTO_URI)
                    val thumbIdx = cursor.getColumnIndex(ContactsContract.Profile.PHOTO_THUMBNAIL_URI)
                    val photo = if (photoIdx >= 0) cursor.getString(photoIdx) else null
                    val thumb = if (thumbIdx >= 0) cursor.getString(thumbIdx) else null
                    return@withContext photo?.takeIf { it.isNotBlank() } ?: thumb?.takeIf { it.isNotBlank() }
                }
            }
            null
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun mapPhoneLabelToType(label: String): Int {
        return when (label.lowercase()) {
            "home" -> ContactsContract.CommonDataKinds.Phone.TYPE_HOME
            "work" -> ContactsContract.CommonDataKinds.Phone.TYPE_WORK
            "other" -> ContactsContract.CommonDataKinds.Phone.TYPE_OTHER
            else -> ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
        }
    }
}
