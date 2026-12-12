package app.watchlater.morphe.patches

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.InstructionLocation.MatchAfterWithin
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.patch.resourceXmlOrNull
import app.morphe.patcher.string
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.watchlater.morphe.patches.Constants.COMPATIBILITY_YOUTUBE
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import java.nio.file.Files
import java.nio.file.StandardCopyOption

private const val ADDON_PREFS_PATH = "morphe_addon_prefs.xml"
private const val ADDON_CLASS = "Lapp/watchlater/morphe/extension/WatchLaterTriageAddOn;"
private const val CONTROLLER_CLASS = "Lapp/watchlater/morphe/extension/WatchLaterTriageController;"
private const val CHIP_BADGE_CLASS = "Lapp/watchlater/morphe/extension/WatchLaterChipBadge;"
private const val TOOLBAR_BUTTON_CLASS = "Lapp/watchlater/morphe/extension/WatchLaterToolbarButton;"
private const val MORPHE_ADDON_MANAGER_CLASS = "Lapp/morphe/extension/youtube/addon/AddOnManager;"
private const val MORPHE_PREF_FRAGMENT_CLASS = "Lapp/morphe/extension/youtube/settings/preference/YouTubePreferenceFragment;"
private const val MORPHE_TOOLBAR_PATCH_CLASS = "Lapp/morphe/extension/youtube/patches/ToolBarPatch;"
private const val MORPHE_ORIGINAL_TITLES_CLASS = "Lapp/morphe/extension/youtube/patches/originaltitles/RestoreOriginalTitlesPatch;"
private const val MORPHE_DISABLE_PLAYLIST_AUTOPLAY_CLASS = "Lapp/morphe/extension/youtube/patches/DisablePlaylistAutoplayPatch;"
private val MORPHE_BROWSE_ID_CLASSES = listOf(
    "Lapp/morphe/extension/youtube/patches/components/LayoutComponentsFilter;",
    "Lapp/morphe/extension/youtube/patches/PlaylistSearchPatch;",
    "Lapp/morphe/extension/youtube/patches/ChannelSearchPatch;",
)

private object EngagementPanelControllerFingerprint : Fingerprint(
    returnType = "L",
    parameters = listOf("L", "L", "Z", "Z"),
    filters = listOf(
        string("EngagementPanelController: cannot show EngagementPanel before EngagementPanelController.init() has been called."),
        methodCall(smali = "Lj$/util/Optional;->orElse(Ljava/lang/Object;)Ljava/lang/Object;"),
        methodCall(smali = "Lj$/util/Optional;->orElse(Ljava/lang/Object;)Ljava/lang/Object;"),
        opcode(opcode = Opcode.CHECK_CAST, location = MatchAfterWithin(4)),
        opcode(opcode = Opcode.IF_EQZ, location = MatchAfterImmediately()),
        opcode(opcode = Opcode.IGET_OBJECT, location = MatchAfterWithin(40)),
        literal(45615449L),
        methodCall(smali = "Ljava/util/ArrayDeque;->iterator()Ljava/util/Iterator;"),
        fieldAccess(
            opcode = Opcode.IGET_OBJECT,
            type = "Ljava/lang/String;",
            location = MatchAfterWithin(10)
        )
    )
)

private val DRAWABLE_FILES = listOf(
    "morphe_yt_wl_delete.xml",
    "morphe_yt_wl_audio.xml",
    "morphe_yt_wl_triage.xml",
)

private val STRINGS = listOf(
    "morphe_wl_triage_category_title" to "Watch Later Triage",
    "morphe_wl_triage_enabled_title" to "Enable Watch Later triage",
    "morphe_wl_triage_enabled_summary" to "Adds top toolbar launcher and player overlay triage buttons synced with Switchyard",
    "morphe_wl_triage_server_url_title" to "Switchyard server URL",
    "morphe_wl_triage_server_url_summary" to "Base URL of your Switchyard instance (default: https://chaozz.ar)",
    "morphe_wl_triage_api_token_title" to "Device bearer token",
    "morphe_wl_triage_api_token_summary" to "Scoped Watch Later token (sy_tok_...) created in Switchyard",
    "morphe_wl_triage_countdown_sec_title" to "Completion countdown seconds",
    "morphe_wl_triage_countdown_sec_summary" to "Fallback countdown seconds when prompting on video end",
    "morphe_wl_triage_toolbar_desc" to "Watch Later triage",
    "morphe_wl_triage_skip_desc" to "Skip Watch Later video (%1\$d skips left)",
    "morphe_wl_triage_delete_desc" to "Remove from Watch Later",
    "morphe_wl_triage_audio_desc" to "Save as Audio and remove from Watch Later",
    "morphe_wl_triage_setup_title" to "Configure Watch Later triage",
    "morphe_wl_triage_setup_message" to "Enter your Switchyard base URL and scoped Watch Later bearer token (sy_tok_...).",
    "morphe_wl_triage_setup_server_hint" to "https://chaozz.ar",
    "morphe_wl_triage_setup_token_hint" to "sy_tok_...",
    "morphe_wl_triage_setup_save" to "Save & Connect",
    "morphe_wl_triage_menu_title" to "Watch Later triage",
    "morphe_wl_triage_menu_start" to "Play next shuffled video",
    "morphe_wl_triage_menu_reshuffle" to "Reshuffle queue",
    "morphe_wl_triage_menu_sync" to "Sync Watch Later now",
    "morphe_wl_triage_menu_configure" to "Configure server & token",
    "morphe_wl_triage_menu_exit" to "Exit triage mode",
    "morphe_wl_triage_complete_title" to "Finished Watch Later video",
    "morphe_wl_triage_complete_countdown" to "Removing from Watch Later in %1\$ds\u2026",
    "morphe_wl_triage_complete_manual" to "Remove this video from Watch Later and play next?",
    "morphe_wl_triage_complete_remove_next" to "Remove & Next",
    "morphe_wl_triage_complete_keep_next" to "Keep & Next",
    "morphe_wl_triage_toast_loading" to "Loading Watch Later triage queue\u2026",
    "morphe_wl_triage_toast_skipped" to "Skipped (%1\$d skips left)",
    "morphe_wl_triage_toast_overflowed" to "6th skip \u2014 moved to %1\$s",
    "morphe_wl_triage_toast_deleted" to "Removed from Watch Later",
    "morphe_wl_triage_toast_saved_audio" to "Saved as Audio & removed from Watch Later",
    "morphe_wl_triage_toast_completed_removed" to "Removed watched video from Watch Later",
    "morphe_wl_triage_toast_completed_kept" to "Kept in Watch Later",
    "morphe_wl_triage_toast_queue_empty" to "Watch Later queue is empty",
    "morphe_wl_triage_toast_exited" to "Exited Watch Later triage",
    "morphe_wl_triage_toast_reshuffled" to "Queue reshuffled",
    "morphe_wl_triage_toast_sync_started" to "Watch Later sync started on Switchyard",
    "morphe_wl_triage_toast_auth_invalid" to "Device token rejected or missing \u2014 tap Watch Later icon to configure",
    "morphe_wl_triage_toast_cookies_expired" to "Switchyard YouTube cookies need refresh",
    "morphe_wl_triage_toast_error" to "Watch Later error: %1\$s",
)

@Suppress("unused")
val watchLaterTriagePatch = patch(
    name = "Watch Later triage",
    description = "Standalone Morphe add-on for shuffled Watch Later triage synced with Switchyard.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_YOUTUBE)

    extendWith("extensions/watchlater.mpe")

    execute {
        val classLoader = object {}.javaClass.classLoader
        val drawableDir = resourceFile("res/drawable", copy = false).toPath()
        Files.createDirectories(drawableDir)
        for (fileName in DRAWABLE_FILES) {
            val stream = classLoader.getResourceAsStream("watchlatertriage/drawable/$fileName")
                ?: throw PatchException("Missing bundled drawable: $fileName")
            stream.use {
                Files.copy(it, drawableDir.resolve(fileName), StandardCopyOption.REPLACE_EXISTING)
            }
        }

        resourceXml("res/values/strings.xml", copy = false).use { xml ->
            val existingNames = xml.root.children
                .filter { it.tag == "string" }
                .mapNotNull { it.attribute("name") }
                .toHashSet()
            for ((name, value) in STRINGS) {
                if (existingNames.add(name)) {
                    xml.root.appendChild("string") {
                        setAttribute("name", name)
                        text = value
                    }
                }
            }
        }

        val addOnFile = resourceFile(ADDON_PREFS_PATH, copy = false)
        if (!addOnFile.exists()) {
            addOnFile.writeText(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <morphe-add-on-preferences xmlns:android="http://schemas.android.com/apk/res/android" />
                """.trimIndent()
            )
        }

        (resourceXmlOrNull(ADDON_PREFS_PATH) ?: resourceXml(ADDON_PREFS_PATH, copy = false)).use { prefs ->
            prefs.root.appendChild("screen") {
                setAttribute("key", "morphe_general_screen")
                appendChild("app.morphe.extension.shared.settings.preference.TitledPreferenceCategory") {
                    setAttribute("android:key", "morphe_wl_triage_category_sort_by_unsorted")
                    setAttribute("android:title", "@string/morphe_wl_triage_category_title")

                    appendChild("app.morphe.extension.shared.settings.preference.BooleanSettingPreference") {
                        setAttribute("android:key", "morphe_wl_triage_enabled")
                        setAttribute("android:title", "@string/morphe_wl_triage_enabled_title")
                        setAttribute("android:summary", "@string/morphe_wl_triage_enabled_summary")
                    }

                    appendChild("app.morphe.extension.shared.settings.preference.ResettableEditTextPreference") {
                        setAttribute("android:key", "morphe_wl_triage_server_url")
                        setAttribute("android:title", "@string/morphe_wl_triage_server_url_title")
                        setAttribute("android:summary", "@string/morphe_wl_triage_server_url_summary")
                        setAttribute("android:inputType", "text")
                    }

                    appendChild("app.morphe.extension.shared.settings.preference.ResettableEditTextPreference") {
                        setAttribute("android:key", "morphe_wl_triage_api_token")
                        setAttribute("android:title", "@string/morphe_wl_triage_api_token_title")
                        setAttribute("android:summary", "@string/morphe_wl_triage_api_token_summary")
                        setAttribute("android:inputType", "text")
                    }

                    appendChild("app.morphe.extension.shared.settings.preference.ResettableEditTextPreference") {
                        setAttribute("android:key", "morphe_wl_triage_countdown_sec")
                        setAttribute("android:title", "@string/morphe_wl_triage_countdown_sec_title")
                        setAttribute("android:summary", "@string/morphe_wl_triage_countdown_sec_summary")
                        setAttribute("android:inputType", "number")
                    }
                }
            }
        }
    }

    finalize {
        val addOnManagerClass = mutableClassDefByOrNull(MORPHE_ADDON_MANAGER_CLASS)
            ?: throw PatchException(
                "Could not find Morphe AddOnManager. Keep official Morphe YouTube patches enabled alongside this add-on."
            )

        val registerAddOnsMethod = addOnManagerClass.methods.firstOrNull {
            it.name == "registerAddOns" && it.parameterTypes.isEmpty() && it.returnType == "V"
        } ?: throw PatchException("Could not find AddOnManager.registerAddOns()")

        registerAddOnsMethod.addInstruction(
            0,
            "invoke-static {}, $ADDON_CLASS->register()V"
        )

        mutableClassDefByOrNull(MORPHE_PREF_FRAGMENT_CLASS)?.methods?.firstOrNull {
            it.name == "initialize" && it.parameterTypes.isEmpty() && it.returnType == "V"
        }?.addInstruction(
            0,
            "invoke-static {}, $MORPHE_ADDON_MANAGER_CLASS->ensureLoaded()V"
        )

        mutableClassDefByOrNull(MORPHE_TOOLBAR_PATCH_CLASS)?.methods?.firstOrNull {
            it.name == "hookToolBar" &&
                it.parameterTypes == listOf("Ljava/lang/String;", "Landroid/view/View;", "Landroid/widget/ImageView;") &&
                it.returnType == "V"
        }?.addInstructions(
            0,
            "invoke-static { p0, p1, p2 }, $TOOLBAR_BUTTON_CLASS->onToolbarButton(Ljava/lang/String;Landroid/view/View;Landroid/widget/ImageView;)V"
        )

        // Hook browse ID changes (including VLWL Watch Later playlist page).
        MORPHE_BROWSE_ID_CLASSES.forEach { targetClass ->
            mutableClassDefByOrNull(targetClass)?.methods?.firstOrNull {
                it.name == "setBrowseId" &&
                    it.parameterTypes == listOf("Ljava/lang/String;") &&
                    it.returnType == "V"
            }?.addInstruction(
                0,
                "invoke-static/range { p0 .. p0 }, $CONTROLLER_CLASS->onBrowseIdChanged(Ljava/lang/String;)V"
            )
        }

        // Decorate Watch Later queue panel & native playlist row titles, and Litho VLWL titles.
        mutableClassDefByOrNull(MORPHE_ORIGINAL_TITLES_CLASS)?.methods?.let { methods ->
            methods.firstOrNull {
                it.name == "restoreOriginalTitle" &&
                    it.parameterTypes == listOf("Landroid/widget/TextView;", "Ljava/lang/String;") &&
                    it.returnType == "V"
            }?.apply {
                val instructions = implementation?.instructions.orEmpty()
                instructions.indices
                    .filter { instructions[it].opcode == Opcode.RETURN_VOID }
                    .asReversed()
                    .forEach { returnIndex ->
                        addInstructionsAtControlFlowLabel(
                            returnIndex,
                            "invoke-static/range { p0 .. p1 }, $CHIP_BADGE_CLASS->decorateTitleView(Landroid/widget/TextView;Ljava/lang/String;)V"
                        )
                    }
            }

            methods.firstOrNull {
                it.name == "onLithoTextLoaded" &&
                    it.parameterTypes == listOf(
                        "Lapp/morphe/extension/shared/patches/components/ContextInterface;",
                        "Ljava/lang/CharSequence;"
                    ) &&
                    it.returnType == "Ljava/lang/CharSequence;"
            }?.apply {
                val instructions = implementation?.instructions.orEmpty()
                instructions.indices
                    .filter { instructions[it].opcode == Opcode.RETURN_OBJECT }
                    .asReversed()
                    .forEach { returnIndex ->
                        val reg = getInstruction<OneRegisterInstruction>(returnIndex).registerA
                        addInstructionsAtControlFlowLabel(
                            returnIndex,
                            """
                                invoke-static/range { v$reg .. v$reg }, $CHIP_BADGE_CLASS->decorateLithoText(Ljava/lang/CharSequence;)Ljava/lang/CharSequence;
                                move-result-object v$reg
                            """
                        )
                    }
            }
        }

        // Suppress auto-opening the fullscreen side playlist panel when Watch Later triage advances.
        EngagementPanelControllerFingerprint.matchOrNull()?.let { match ->
            val panelIdField = match.instructionMatches.last().fieldReference
            val panelIdIndex = match.instructionMatches[5].index
            val instr = match.method.getInstruction<TwoRegisterInstruction>(panelIdIndex)
            val panelIdRegister = "v${instr.registerA}"
            val panelRegister = "v${instr.registerB}"
            match.method.addInstructions(
                panelIdIndex,
                """
                    if-eqz $panelRegister, :wl_panel_null_check
                    iget-object $panelIdRegister, $panelRegister, $panelIdField
                    invoke-static { $panelIdRegister }, $CONTROLLER_CLASS->shouldSuppressEngagementPanel(Ljava/lang/String;)Z
                    move-result $panelIdRegister
                    if-eqz $panelIdRegister, :wl_panel_shown
                    const/4 $panelIdRegister, 0x0
                    return-object $panelIdRegister
                    :wl_panel_shown
                    :wl_panel_null_check
                    nop
                """
            )
        }

        // Prevent YouTube's &list=WL playlist auto-advance from interrupting the completion prompt.
        mutableClassDefByOrNull(MORPHE_DISABLE_PLAYLIST_AUTOPLAY_CLASS)?.methods?.firstOrNull {
            it.name == "shouldSkipPlaylistAutoplay" &&
                it.parameterTypes == listOf("Ljava/lang/Enum;") &&
                it.returnType == "Z" &&
                (it.implementation?.registerCount ?: 0) >= 2
        }?.addInstructions(
            0,
            """
                invoke-static { p0 }, $CONTROLLER_CLASS->shouldSkipPlaylistAutoplay(Ljava/lang/Enum;)Z
                move-result v0
                if-eqz v0, :wl_continue_autoplay
                return v0
                :wl_continue_autoplay
                nop
            """
        )
    }
}
