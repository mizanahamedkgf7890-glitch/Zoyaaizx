package com.zoya.ai.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.zoya.ai.model.AnimeExpression
import com.zoya.ai.model.CompanionActionInfo
import com.zoya.ai.model.ContactCandidate
import java.util.Locale

object ContactCallManager {

    private val FAMILY_ALIAS_MAP: Map<String, List<String>> = mapOf(
        "papa" to listOf("papa", "dad", "father", "abbu", "pappa", "pitaji", "baba"),
        "dad" to listOf("dad", "papa", "father"),
        "mummy" to listOf("mummy", "mom", "mother", "maa", "ammi", "mama"),
        "mom" to listOf("mom", "mummy", "mother", "maa"),
        "bhai" to listOf("bhai", "brother", "bhaiya"),
        "didi" to listOf("didi", "sister", "sis")
    )

    fun hasContactsPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasCallPhonePermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun expandQueryAliases(rawQuery: String): List<String> {
        val clean = rawQuery.trim().lowercase(Locale.ROOT)
        if (clean.isEmpty()) return emptyList()
        val aliases = FAMILY_ALIAS_MAP[clean]
        return if (aliases != null) {
            (listOf(clean) + aliases).distinct()
        } else {
            listOf(clean)
        }
    }

    fun searchContacts(context: Context, query: String): List<ContactCandidate> {
        if (!hasContactsPermission(context)) return emptyList()
        val terms = expandQueryAliases(query)
        if (terms.isEmpty()) return emptyList()

        val results = mutableListOf<ContactCandidate>()
        val seenNumbers = mutableSetOf<String>()

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL
        )

        val selectionParts = terms.map { "LOWER(${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME}) LIKE ?" }
        val selection = selectionParts.joinToString(" OR ")
        val selectionArgs = terms.map { "%$it%" }.toTypedArray()

        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val typeIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.TYPE)
                val labelIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.LABEL)

                while (cursor.moveToNext() && results.size < 12) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val rawNumber = cursor.getString(numIdx)?.trim().orEmpty()
                    val normalizedNum = normalizePhoneNumber(rawNumber)
                    if (name.isEmpty() || normalizedNum.isEmpty() || !seenNumbers.add(normalizedNum)) {
                        continue
                    }
                    val typeInt = cursor.getInt(typeIdx)
                    val customLabel = cursor.getString(labelIdx)
                    val typeLabel = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                        context.resources,
                        typeInt,
                        customLabel
                    ).toString()

                    results.add(
                        ContactCandidate(
                            id = cursor.getString(idIdx).orEmpty(),
                            displayName = name,
                            phoneNumber = rawNumber,
                            phoneTypeLabel = typeLabel
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        } catch (_: Exception) {
            return emptyList()
        }

        return rankCandidates(results, query)
    }

    fun rankCandidates(candidates: List<ContactCandidate>, rawQuery: String): List<ContactCandidate> {
        val q = rawQuery.trim().lowercase(Locale.ROOT)
        return candidates.sortedWith(
            compareByDescending<ContactCandidate> { it.displayName.lowercase(Locale.ROOT) == q }
                .thenByDescending { it.displayName.lowercase(Locale.ROOT).startsWith(q) }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
        )
    }

    fun isVoiceConfirmationPositive(transcript: String): Boolean {
        val clean = transcript.trim().lowercase(Locale.ROOT)
        return Regex("^(?:yes|yeah|yep|haan|ha|han|ji haan|ji हां|जी हाँ|जी हां|जी|ji|ok|okay|confirm|call karo|call|laga do|theek hai|sure|हाँ|हां|कॉल करो|लगा दो|ठीक है)(?=$|[\\s,.!?।])")
            .containsMatchIn(clean)
    }

    fun isVoiceConfirmationNegative(transcript: String): Boolean {
        val clean = transcript.trim().lowercase(Locale.ROOT)
        return Regex("^(?:no|nope|nahi|mat|cancel|stop|band karo|rehne do|dont|don't|नहीं|नही|मत|कैंसल|बंद करो|रुको)(?=$|[\\s,.!?।])")
            .containsMatchIn(clean)
    }

    fun executeConfirmedCall(context: Context, contact: ContactCandidate): CompanionCommandOutcome {
        val telUri = Uri.fromParts("tel", contact.phoneNumber, null)
        val hasCallPerm = hasCallPhonePermission(context)

        if (hasCallPerm) {
            val callIntent = Intent(Intent.ACTION_CALL, telUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (tryStartActivity(context, callIntent)) {
                return CompanionCommandOutcome(
                    spokenReply = "${contact.displayName} ko call lagayi ja rahi hai.",
                    expression = AnimeExpression.HAPPY,
                    actionInfo = CompanionActionInfo("Calling Contact", "${contact.displayName} · ${contact.phoneNumber}")
                )
            }
        }

        val dialIntent = Intent(Intent.ACTION_DIAL, telUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (tryStartActivity(context, dialIntent)) {
            CompanionCommandOutcome(
                spokenReply = "${contact.displayName} ka number dialer me open kar diya hai. Aap call button daba kar baat kar sakte hain.",
                expression = AnimeExpression.HAPPY,
                actionInfo = CompanionActionInfo("Dialer Ready", "${contact.displayName} · ${contact.phoneNumber}")
            )
        } else {
            CompanionCommandOutcome(
                spokenReply = "Is device par Phone dialer available nahi mila, isliye call start nahi ho saki.",
                expression = AnimeExpression.CARING
            )
        }
    }

    private fun normalizePhoneNumber(raw: String): String {
        return raw.replace(Regex("[^+0-9]"), "")
    }

    private fun tryStartActivity(context: Context, intent: Intent): Boolean {
        return try {
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }
}
