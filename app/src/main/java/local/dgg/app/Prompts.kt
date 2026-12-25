package local.dgg.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.EditText
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse

/** GeckoView has no built-in dialogs, so alerts, confirms and dropdowns are drawn here. */
class Prompts(private val activity: Activity, private val files: Files) : PromptDelegate {

    override fun onAlertPrompt(session: GeckoSession, prompt: PromptDelegate.AlertPrompt): GeckoResult<PromptResponse>? {
        val result = GeckoResult<PromptResponse>()
        dialog(prompt.title, prompt.message)
            .setPositiveButton("OK", null)
            .setOnDismissListener { result.complete(prompt.dismiss()) }
            .show()
        return result
    }

    override fun onButtonPrompt(session: GeckoSession, prompt: PromptDelegate.ButtonPrompt): GeckoResult<PromptResponse>? {
        val result = GeckoResult<PromptResponse>()
        dialog(prompt.title, prompt.message)
            .setPositiveButton("OK") { _, _ -> result.complete(prompt.confirm(PromptDelegate.ButtonPrompt.Type.POSITIVE)) }
            .setNegativeButton("Cancel") { _, _ -> result.complete(prompt.confirm(PromptDelegate.ButtonPrompt.Type.NEGATIVE)) }
            .setOnCancelListener { result.complete(prompt.dismiss()) }
            .show()
        return result
    }

    override fun onTextPrompt(session: GeckoSession, prompt: PromptDelegate.TextPrompt): GeckoResult<PromptResponse>? {
        val result = GeckoResult<PromptResponse>()
        val input = EditText(activity).apply { setText(prompt.defaultValue.orEmpty()) }
        dialog(prompt.title, prompt.message)
            .setView(input)
            .setPositiveButton("OK") { _, _ -> result.complete(prompt.confirm(input.text.toString())) }
            .setNegativeButton("Cancel") { _, _ -> result.complete(prompt.dismiss()) }
            .setOnCancelListener { result.complete(prompt.dismiss()) }
            .show()
        return result
    }

    override fun onChoicePrompt(session: GeckoSession, prompt: ChoicePrompt): GeckoResult<PromptResponse>? {
        // Flatten <optgroup> menus into one list.
        val choices = prompt.choices.flatMap { it.items?.toList() ?: listOf(it) }.filter { !it.separator && !it.disabled }
        val labels = choices.map { it.label }.toTypedArray()
        val result = GeckoResult<PromptResponse>()
        val builder = dialog(prompt.title, null).setOnCancelListener { result.complete(prompt.dismiss()) }
        if (prompt.type == ChoicePrompt.Type.MULTIPLE) {
            val picked = BooleanArray(choices.size) { choices[it].selected }
            builder.setMultiChoiceItems(labels, picked) { _, i, on -> picked[i] = on }
                .setPositiveButton("OK") { _, _ ->
                    val ids = choices.filterIndexed { i, _ -> picked[i] }.map { it.id }
                    result.complete(prompt.confirm(ids.toTypedArray()))
                }
        } else {
            builder.setItems(labels) { _, i -> result.complete(prompt.confirm(choices[i].id)) }
        }
        builder.show()
        return result
    }

    override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: PromptDelegate.BeforeUnloadPrompt): GeckoResult<PromptResponse>? {
        val result = GeckoResult<PromptResponse>()
        dialog("Leave this page?", "Unsaved changes will be lost.")
            .setPositiveButton("Leave") { _, _ -> result.complete(prompt.confirm(AllowOrDeny.ALLOW)) }
            .setNegativeButton("Stay") { _, _ -> result.complete(prompt.confirm(AllowOrDeny.DENY)) }
            .setOnCancelListener { result.complete(prompt.confirm(AllowOrDeny.DENY)) }
            .show()
        return result
    }

    override fun onFilePrompt(session: GeckoSession, prompt: PromptDelegate.FilePrompt): GeckoResult<PromptResponse>? {
        // Choosing whole folders isn't supported.
        if (prompt.type == PromptDelegate.FilePrompt.Type.FOLDER) return null
        val result = GeckoResult<PromptResponse>()
        files.pick(prompt.type == PromptDelegate.FilePrompt.Type.MULTIPLE) { picked ->
            result.complete(if (picked.isEmpty()) prompt.dismiss() else prompt.confirm(activity, picked.toTypedArray()))
        }
        return result
    }

    override fun onDateTimePrompt(session: GeckoSession, prompt: PromptDelegate.DateTimePrompt): GeckoResult<PromptResponse>? {
        val example = when (prompt.type) {
            PromptDelegate.DateTimePrompt.Type.DATE -> "2027-01-31"
            PromptDelegate.DateTimePrompt.Type.MONTH -> "2027-01"
            PromptDelegate.DateTimePrompt.Type.WEEK -> "2027-W05"
            PromptDelegate.DateTimePrompt.Type.TIME -> "18:30"
            else -> "2027-01-31T18:30"
        }
        return askText(prompt, "Type it like $example", prompt.defaultValue) { prompt.confirm(it) }
    }

    override fun onColorPrompt(session: GeckoSession, prompt: PromptDelegate.ColorPrompt): GeckoResult<PromptResponse>? =
        askText(prompt, "Type a color like #5cb3ff", prompt.defaultValue) { prompt.confirm(it) }

    override fun onRepostConfirmPrompt(session: GeckoSession, prompt: PromptDelegate.RepostConfirmPrompt): GeckoResult<PromptResponse>? {
        val result = GeckoResult<PromptResponse>()
        dialog("Send again?", "Reloading this page repeats what you just submitted.")
            .setPositiveButton("Send again") { _, _ -> result.complete(prompt.confirm(AllowOrDeny.ALLOW)) }
            .setNegativeButton("Cancel") { _, _ -> result.complete(prompt.confirm(AllowOrDeny.DENY)) }
            .setOnCancelListener { result.complete(prompt.confirm(AllowOrDeny.DENY)) }
            .show()
        return result
    }

    override fun onSharePrompt(session: GeckoSession, prompt: PromptDelegate.SharePrompt): GeckoResult<PromptResponse>? {
        val text = listOfNotNull(prompt.text, prompt.uri).joinToString("\n")
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        val outcome = try {
            activity.startActivity(Intent.createChooser(send, prompt.title))
            PromptDelegate.SharePrompt.Result.SUCCESS
        } catch (e: ActivityNotFoundException) {
            PromptDelegate.SharePrompt.Result.FAILURE
        }
        return GeckoResult.fromValue(prompt.confirm(outcome))
    }

    private fun askText(
        prompt: PromptDelegate.BasePrompt,
        hint: String,
        current: String?,
        confirm: (String) -> PromptResponse,
    ): GeckoResult<PromptResponse> {
        val result = GeckoResult<PromptResponse>()
        val input = EditText(activity).apply { setText(current.orEmpty()) }
        dialog(prompt.title, hint)
            .setView(input)
            .setPositiveButton("OK") { _, _ -> result.complete(confirm(input.text.toString().trim())) }
            .setNegativeButton("Cancel") { _, _ -> result.complete(prompt.dismiss()) }
            .setOnCancelListener { result.complete(prompt.dismiss()) }
            .show()
        return result
    }

    private fun dialog(title: String?, message: String?) =
        AlertDialog.Builder(activity).setTitle(title).setMessage(message)
}
