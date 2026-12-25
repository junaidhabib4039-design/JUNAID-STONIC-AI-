package com.junaid.ai.automation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

enum class PlanStepStatus { PENDING, RUNNING, VERIFIED, FAILED, CANCELLED }

data class PlanStep(
    val id: Int,
    val description: String,
    val actionType: String, // CHECK_ACCESSIBILITY, OPEN_APP, SEARCH_YOUTUBE, SEARCH_IN_APP, TAP_FIRST_VIDEO, TAP_LIKE, TAP, TYPE, SCROLL, ANALYZE, BACK, HOME, VERIFY
    val target: String = "",
    val inputValue: String = "",
    val status: PlanStepStatus = PlanStepStatus.PENDING
)

data class ExecutionPlan(
    val id: Long,
    val goal: String,
    val steps: List<PlanStep>,
    val isRunning: Boolean = false,
    val summary: String = ""
)

/**
 * Module 15: Multi-Step Autonomous Task Planner & Universal Phone Controller.
 */
class TaskPlannerEngine(private val appControl: AppControlManager) {

    private val _activePlan = MutableStateFlow<ExecutionPlan?>(null)
    val activePlan: StateFlow<ExecutionPlan?> = _activePlan

    private var runningJob: Job? = null

    fun createPlan(goal: String, rawSteps: List<String>): ExecutionPlan {
        val steps = buildList {
            add(PlanStep(0, "Verify Accessibility permission", "CHECK_ACCESSIBILITY"))
            rawSteps.forEachIndexed { idx, rawDesc ->
                // Strip leading numbering like "1. " or "Step 1: "
                val desc = rawDesc.replace(Regex("^\\s*(step\\s*)?\\d+[.:)\\-]\\s*", RegexOption.IGNORE_CASE), "").trim()
                val lower = desc.lowercase()
                val type = when {
                    lower.contains("youtube") && lower.contains("search") -> "SEARCH_YOUTUBE"
                    lower.contains("first video") || (lower.contains("tap") && lower.contains("video")) -> "TAP_FIRST_VIDEO"
                    lower.contains("like") && !lower.contains("dislike") -> "TAP_LIKE"
                    lower.startsWith("open ") || lower.startsWith("launch ") -> "OPEN_APP"
                    lower.startsWith("search ") -> "SEARCH_IN_APP"
                    lower.startsWith("tap ") || lower.startsWith("click ") || lower.startsWith("press ") -> "TAP"
                    lower.startsWith("type ") || lower.startsWith("enter ") -> "TYPE"
                    lower.contains("scroll") -> "SCROLL"
                    lower.contains("analy") || lower.contains("screen") -> "ANALYZE"
                    lower.contains("go back") || lower == "back" -> "BACK"
                    lower.contains("go home") || lower == "home" -> "HOME"
                    else -> "TAP"
                }
                add(PlanStep(idx + 1, desc, type, target = desc))
            }
        }
        val plan = ExecutionPlan(id = System.currentTimeMillis(), goal = goal, steps = steps)
        _activePlan.value = plan
        return plan
    }

    suspend fun executeCurrentPlan() = coroutineScope {
        val current = _activePlan.value ?: return@coroutineScope
        runningJob?.cancel()
        runningJob = launch {
            _activePlan.value = current.copy(isRunning = true, summary = "Executing plan...")
            val updated = current.steps.toMutableList()

            try {
                for (i in updated.indices) {
                    val step = updated[i]
                    updated[i] = step.copy(status = PlanStepStatus.RUNNING)
                    _activePlan.value = _activePlan.value?.copy(steps = updated.toList())

                    val ok = runSingleStep(step)
                    updated[i] = step.copy(status = if (ok) PlanStepStatus.VERIFIED else PlanStepStatus.FAILED)
                    _activePlan.value = _activePlan.value?.copy(steps = updated.toList())

                    if (!ok) {
                        val hint = if (step.actionType == "CHECK_ACCESSIBILITY") {
                            appControl.openAccessibilitySettings()
                            "Enable 'JUNAID AI Screen Automation' in Accessibility Settings so I can tap, type, scroll & control apps."
                        } else {
                            "Stopped at step ${i + 1}: ${step.description}. Check permissions or screen state."
                        }
                        _activePlan.value = _activePlan.value?.copy(
                            isRunning = false,
                            summary = hint
                        )
                        return@launch
                    }
                    delay(400)
                }

                _activePlan.value = _activePlan.value?.copy(
                    isRunning = false,
                    summary = "All ${updated.size} steps verified complete."
                )
            } catch (_: CancellationException) {
                val cancelledList = updated.map {
                    if (it.status == PlanStepStatus.PENDING || it.status == PlanStepStatus.RUNNING) {
                        it.copy(status = PlanStepStatus.CANCELLED)
                    } else it
                }
                _activePlan.value = _activePlan.value?.copy(
                    isRunning = false,
                    steps = cancelledList,
                    summary = "Task cancelled by Boss."
                )
            }
        }
    }

    fun cancelExecution() {
        runningJob?.cancel()
        runningJob = null
    }

    private suspend fun runSingleStep(step: PlanStep): Boolean {
        val svc = JunaidAccessibilityService.instance
        return when (step.actionType) {
            "CHECK_ACCESSIBILITY" -> svc != null
            "SEARCH_YOUTUBE" -> {
                val query = step.target
                    .replace(Regex("(?i)(open youtube( app)? and search( for)?|search (on )?youtube( app)? for|search for|search)"), "")
                    .trim()
                    .ifBlank { step.target }
                val ok = appControl.openYouTubeSearch(query)
                if (ok) {
                    delay(2100)
                    // If YouTube opened on Home tab instead of search results, automate in-app search!
                    if (svc != null && svc.getActivePackageName() == "com.google.android.youtube") {
                        val summary = svc.captureScreenSummary().joinToString(" ") { "${it.text} ${it.contentDesc}" }
                        if (!summary.contains(query, ignoreCase = true)) {
                            svc.searchInActiveApp(query)
                            delay(1700)
                        }
                    }
                }
                ok
            }
            "SEARCH_IN_APP" -> {
                val query = step.target.replace(Regex("(?i)^search\\s*(for\\s+)?"), "").trim()
                val ok = svc?.searchInActiveApp(query) ?: false
                if (ok) delay(1500)
                ok
            }
            "TAP_FIRST_VIDEO" -> {
                delay(800)
                val tapped = svc?.tapFirstVideoResult() ?: false
                if (tapped) delay(1800)
                tapped
            }
            "TAP_LIKE" -> {
                delay(900)
                svc?.tapLikeButton() ?: false
            }
            "OPEN_APP" -> {
                val appName = step.target
                    .replace(Regex("(?i)^(open|launch)\\s+"), "")
                    .replace(Regex("(?i)\\s+app$"), "")
                    .trim()
                val ok = appControl.openAppByName(appName)
                if (ok) delay(1200)
                ok
            }
            "TAP" -> {
                val label = step.target
                    .replace(Regex("(?i)^(tap|click|press)\\s+(on\\s+)?(the\\s+)?"), "")
                    .replace(Regex("(?i)\\s+button$"), "")
                    .trim()
                svc?.tapByLabel(label) ?: false
            }
            "TYPE" -> {
                val text = step.inputValue.ifBlank {
                    step.target.replace(Regex("(?i)^(type|enter)\\s+"), "").trim()
                }
                svc?.typeTextIntoEditable(text) ?: false
            }
            "SCROLL" -> svc?.scrollScreen(forward = !step.target.contains("up", ignoreCase = true)) ?: false
            "ANALYZE" -> (svc?.analyzeScreenReadable()?.isNotBlank() == true)
            "BACK" -> svc?.goBack() ?: false
            "HOME" -> svc?.goHome() ?: false
            "VERIFY" -> (svc?.captureScreenSummary()?.isNotEmpty() == true)
            else -> false
        }
    }
}
