package com.junaid.ai.autofill

import android.app.assist.AssistStructure
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.view.View
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import com.junaid.ai.security.SecureVault

/**
 * Module 17: Android Autofill Framework Integration.
 * Keeps credentials strictly inside Keystore-backed SecureVault; never sends them to Gemini.
 */
class JunaidAutofillService : AutofillService() {

    override fun onFillRequest(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback
    ) {
        val structure = request.fillContexts.lastOrNull()?.structure ?: run {
            callback.onSuccess(null)
            return
        }

        val parsed = parseStructure(structure)
        if (parsed.usernameId == null && parsed.passwordId == null) {
            callback.onSuccess(null)
            return
        }

        val pkg = structure.activityComponent?.packageName.orEmpty()
        if (pkg.isBlank()) {
            callback.onSuccess(null)
            return
        }
        val vault = SecureVault.getInstance(applicationContext)
        val saved = vault.getAutofillEntry(pkg)

        val responseBuilder = FillResponse.Builder()
        if (saved != null) {
            val presentation = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
                setTextViewText(android.R.id.text1, "JUNAID AI Vault (${saved.first})")
            }
            val datasetBuilder = Dataset.Builder(presentation)
            parsed.usernameId?.let { id ->
                datasetBuilder.setValue(id, AutofillValue.forText(saved.first))
            }
            parsed.passwordId?.let { id ->
                datasetBuilder.setValue(id, AutofillValue.forText(saved.second))
            }
            responseBuilder.addDataset(datasetBuilder.build())
        }

        val saveIds = listOfNotNull(parsed.usernameId, parsed.passwordId).toTypedArray()
        if (saveIds.isNotEmpty()) {
            responseBuilder.setSaveInfo(
                SaveInfo.Builder(
                    SaveInfo.SAVE_DATA_TYPE_USERNAME or SaveInfo.SAVE_DATA_TYPE_PASSWORD,
                    saveIds
                ).build()
            )
        }
        callback.onSuccess(responseBuilder.build())
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure ?: run {
            callback.onSuccess()
            return
        }
        val parsed = parseStructure(structure)
        val pkg = structure.activityComponent?.packageName.orEmpty()
        val username = parsed.usernameText
        val password = parsed.passwordText
        if (pkg.isNotBlank() && !username.isNullOrBlank() && !password.isNullOrBlank()) {
            SecureVault.getInstance(applicationContext).saveAutofillEntry(pkg, username, password)
        }
        callback.onSuccess()
    }

    private data class ParsedFields(
        var usernameId: AutofillId? = null,
        var passwordId: AutofillId? = null,
        var usernameText: String? = null,
        var passwordText: String? = null
    )

    private fun parseStructure(structure: AssistStructure): ParsedFields {
        val result = ParsedFields()
        for (i in 0 until structure.windowNodeCount) {
            traverseNode(structure.getWindowNodeAt(i).rootViewNode, result)
        }
        return result
    }

    private fun traverseNode(node: AssistStructure.ViewNode, out: ParsedFields) {
        val hints = node.autofillHints?.joinToString(" ")?.lowercase().orEmpty()
        val hintText = node.hint?.lowercase().orEmpty()
        val isPassword = hints.contains(View.AUTOFILL_HINT_PASSWORD) || hintText.contains("password")
        val isUsername = hints.contains(View.AUTOFILL_HINT_USERNAME) ||
            hints.contains(View.AUTOFILL_HINT_EMAIL_ADDRESS) ||
            hintText.contains("email") ||
            hintText.contains("user")

        if (isPassword && node.autofillId != null) {
            out.passwordId = node.autofillId
            out.passwordText = node.autofillValue?.textValue?.toString()
        } else if (isUsername && node.autofillId != null) {
            out.usernameId = node.autofillId
            out.usernameText = node.autofillValue?.textValue?.toString()
        }

        for (i in 0 until node.childCount) {
            traverseNode(node.getChildAt(i), out)
        }
    }
}
