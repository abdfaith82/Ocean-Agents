package com.abd.oceanagents

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.min

/**
 * طابور مهام الفريق الدائم — المرحلة 1 (Ocean Agents v1.1).
 *
 * - مهام منظّمة تُحفظ على القرص (team_queue.json) فتبقى بعد إعادة التشغيل.
 * - ترتيب بالاعتماديات (DAG): لا تُرسَل مهمة إلا بعد اكتمال كل ما تعتمد عليه،
 *   ويُرفَض إدخال مهمة تُغلق دورة اعتماديات.
 * - توجيه واعٍ بالقدرة: مطابقة requiredCapability مع الوكلاء، ثم round-robin
 *   فوق المؤهلين، مع سقف تزامن لكل وكيل (افتراضياً مهمتان).
 * - نبض قلب (heartbeat) وكشف التعليق: مهمة بلا نبض > 120 ثانية تُعلَّم STUCK.
 * - إعادة محاولة بتراجع أسّي (30 ثانية، ×2، سقف 10 دقائق) حتى maxAttempts.
 * - سقف الإنفاق: لا تُرسَل مهمة إلى وكيل مدفوع عند بلوغ BudgetGate.capReached()؛
 *   المزوّدات المجانية تبقى مسموحة (نفس منطق Orchestrator.callWithFailover و Pool.ask).
 * - بطاقات أدوار (RoleCard) بأهداف صريحة وقائمة nonGoals وعقد مخرجات متوقعة،
 *   ونقطة تفتيش بشرية للمهام عالية المخاطر: لا إرسال تلقائي قبل موافقة المشغّل.
 *
 * لا يغيّر هذا الملف سلوك Orchestrator الحالي (إجابات متوازية + تحكيم
 * الدمج + جولة النقد) — الطابور طبقة توجيه وإشراف فوقه.
 */

// ---------- أنواع المهام وحالاتها ----------
enum class TaskType {
    GENERAL, RESEARCH, CODING, CODING_REVIEW, DEPLOY;

    /** عالية المخاطر: تتطلب موافقة بشرية دائماً قبل الإرسال. */
    val highStakes: Boolean get() = this == CODING_REVIEW || this == DEPLOY
}

enum class TaskStatus {
    QUEUED, RUNNING, STUCK, PAUSED, DONE, FAILED, WAITING_APPROVAL
}

data class QueuedTask(
    val id: String,
    val type: TaskType,
    val title: String,
    val payload: String,
    val priority: Int = 3, // 1..5 — الأعلى أولاً
    val deadlineMs: Long = 0L, // 0 = بلا موعد نهائي
    val dependsOn: List<String> = emptyList(),
    val requiredCapability: String = "",
    val maxAttempts: Int = 3,
    val attempts: Int = 0,
    val nextAttemptAtMs: Long = 0L,
    val timeoutMs: Long = 600_000L, // 10 دقائق افتراضياً
    val rateLimitPerMin: Int = 0, // 0 = بلا حد
    val status: TaskStatus = TaskStatus.QUEUED,
    val assignee: String = "",
    val costEstimateUsd: Double = 0.0,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val startedAtMs: Long = 0L,
    val lastHeartbeatMs: Long = 0L,
    val error: String = "",
    val expectedOutput: String = "",
    val requiresHumanCheckpoint: Boolean = false,
    val roleCardId: String = "",
    val escalated: Boolean = false
) {
    /** تحتاج موافقة بشرية قبل الإرسال: عَلَم صريح أو نوع عالي المخاطر. */
    val needsApproval: Boolean get() = requiresHumanCheckpoint || type.highStakes

    fun toJson() = JSONObject()
        .put("id", id).put("type", type.name).put("title", title).put("payload", payload)
        .put("priority", priority).put("deadlineMs", deadlineMs)
        .put("dependsOn", JSONArray(dependsOn))
        .put("requiredCapability", requiredCapability)
        .put("maxAttempts", maxAttempts).put("attempts", attempts)
        .put("nextAttemptAtMs", nextAttemptAtMs)
        .put("timeoutMs", timeoutMs).put("rateLimitPerMin", rateLimitPerMin)
        .put("status", status.name).put("assignee", assignee)
        .put("costEstimateUsd", costEstimateUsd)
        .put("createdAtMs", createdAtMs).put("updatedAtMs", updatedAtMs)
        .put("startedAtMs", startedAtMs).put("lastHeartbeatMs", lastHeartbeatMs)
        .put("error", error).put("expectedOutput", expectedOutput)
        .put("requiresHumanCheckpoint", requiresHumanCheckpoint)
        .put("roleCardId", roleCardId).put("escalated", escalated)

    companion object {
        fun fromJson(o: JSONObject): QueuedTask {
            val deps = o.optJSONArray("dependsOn") ?: JSONArray()
            return QueuedTask(
                id = o.getString("id"),
                type = runCatching { TaskType.valueOf(o.optString("type", "GENERAL")) }
                    .getOrDefault(TaskType.GENERAL),
                title = o.optString("title"),
                payload = o.optString("payload"),
                priority = o.optInt("priority", 3).coerceIn(1, 5),
                deadlineMs = o.optLong("deadlineMs", 0L),
                dependsOn = (0 until deps.length()).map { deps.getString(it) },
                requiredCapability = o.optString("requiredCapability", ""),
                maxAttempts = o.optInt("maxAttempts", 3).coerceAtLeast(1),
                attempts = o.optInt("attempts", 0),
                nextAttemptAtMs = o.optLong("nextAttemptAtMs", 0L),
                timeoutMs = o.optLong("timeoutMs", 600_000L),
                rateLimitPerMin = o.optInt("rateLimitPerMin", 0),
                status = runCatching { TaskStatus.valueOf(o.optString("status", "QUEUED")) }
                    .getOrDefault(TaskStatus.QUEUED),
                assignee = o.optString("assignee", ""),
                costEstimateUsd = o.optDouble("costEstimateUsd", 0.0),
                createdAtMs = o.optLong("createdAtMs", 0L),
                updatedAtMs = o.optLong("updatedAtMs", 0L),
                startedAtMs = o.optLong("startedAtMs", 0L),
                lastHeartbeatMs = o.optLong("lastHeartbeatMs", 0L),
                error = o.optString("error", ""),
                expectedOutput = o.optString("expectedOutput", ""),
                requiresHumanCheckpoint = o.optBoolean("requiresHumanCheckpoint", false),
                roleCardId = o.optString("roleCardId", ""),
                escalated = o.optBoolean("escalated", false)
            )
        }
    }
}

// ---------- بطاقات الأدوار ----------
data class RoleCard(
    val id: String,
    val name: String,
    val role: String, // وصف حاد للدور: ماذا يفعل بالضبط
    val nonGoals: List<String> = emptyList(), // ما الذي لا يفعله هذا الدور أبداً
    val expectedOutput: String = "", // عقد المخرجات المتوقعة
    val requiredCapability: String = "",
    val requiresHumanCheckpoint: Boolean = false
) {
    fun toJson() = JSONObject()
        .put("id", id).put("name", name).put("role", role)
        .put("nonGoals", JSONArray(nonGoals))
        .put("expectedOutput", expectedOutput)
        .put("requiredCapability", requiredCapability)
        .put("requiresHumanCheckpoint", requiresHumanCheckpoint)

    companion object {
        fun fromJson(o: JSONObject): RoleCard {
            val ng = o.optJSONArray("nonGoals") ?: JSONArray()
            return RoleCard(
                id = o.getString("id"),
                name = o.optString("name"),
                role = o.optString("role"),
                nonGoals = (0 until ng.length()).map { ng.getString(it) },
                expectedOutput = o.optString("expectedOutput", ""),
                requiredCapability = o.optString("requiredCapability", ""),
                requiresHumanCheckpoint = o.optBoolean("requiresHumanCheckpoint", false)
            )
        }
    }
}

object RoleCardDefaults {
    val BUILT_IN: List<RoleCard> = listOf(
        RoleCard(
            id = "role-lead", name = "القائد / المخطط",
            role = "يخطّط الهدف إلى خطوات متسلسلة قابلة للتنفيذ والتحقق، ويجمع نتائج الوكلاء في إجابة نهائية واحدة محكَّمة.",
            nonGoals = listOf("لا يكتب الكود النهائي", "لا يبحث في الويب بنفسه", "لا ينفّذ خطوات التنفيذ"),
            expectedOutput = "خطة: قائمة خطوات مرقّمة قصيرة (3-6 خطوات) بصيغة JSON، ثم إجابة نهائية مدمجة مع المصادر ودرجة الثقة.",
            requiredCapability = "planning", requiresHumanCheckpoint = false
        ),
        RoleCard(
            id = "role-researcher", name = "الباحث",
            role = "يجمع الحقائق والأدلة من المصادر المتاحة، ويفصل بين ما هو مؤكد وما هو غير مؤكد، ويذكر ما الذي يؤكده.",
            nonGoals = listOf("لا يخترع مصدراً", "لا يكتب الكود", "لا يصدر حكماً نهائياً"),
            expectedOutput = "ملخص منقّط: كل نقطة مع مصدرها أو دليلها، ثم «غير مؤكد» وما الذي يؤكده، بحد أقصى 800 كلمة.",
            requiredCapability = "research", requiresHumanCheckpoint = false
        ),
        RoleCard(
            id = "role-coder", name = "المبرمج",
            role = "يكتب كوداً كاملاً قابلاً للتشغيل بلا اختصارات وبلا تعليقات نائبة، مع مسار كل ملف بصيغة ```file:path.",
            nonGoals = listOf("لا يترك «...» أو TODO", "لا يغيّر واجهات برمجية متفقاً عليها دون ذكر ذلك", "لا ينشر الكود بنفسه"),
            expectedOutput = "ملفات كاملة بصيغة ```file:path ثم الكود ثم ```، مع شرح قصير جداً خارج الكتل.",
            requiredCapability = "coding", requiresHumanCheckpoint = false
        ),
        RoleCard(
            id = "role-reviewer", name = "المراجع / الناقد",
            role = "يراجع المسودات والكود بدقة: أخطاء منطقية وحسابية، ادعاءات بلا دليل، ثغرات أمنية، وحالات حدّية مفقودة — مع إصلاح مقترح لكل نقطة.",
            nonGoals = listOf("لا يعيد كتابة المسودة", "لا يوافق على عمل لم يفحصه", "لا يتجاوز نقطة دون ذكرها"),
            expectedOutput = "قائمة مرقّمة بالمشاكل مع إصلاح لكل منها، أو «سليم» مع أهم تحسين واحد مقترح.",
            requiredCapability = "review", requiresHumanCheckpoint = true
        )
    )
}

class RoleCardStore(private val ctx: Context) {
    private val file get() = File(ctx.filesDir, "team_roles.json")

    fun load(): List<RoleCard> = runCatching {
        if (!file.exists()) RoleCardDefaults.BUILT_IN else {
            val arr = JSONArray(file.readText())
            val list = (0 until arr.length()).map { RoleCard.fromJson(arr.getJSONObject(it)) }
            if (list.isEmpty()) RoleCardDefaults.BUILT_IN else list
        }
    }.getOrDefault(RoleCardDefaults.BUILT_IN)

    fun save(list: List<RoleCard>) {
        runCatching {
            val tmp = File(ctx.filesDir, "team_roles.json.tmp")
            tmp.writeText(JSONArray(list.take(50).map { it.toJson() }).toString())
            tmp.renameTo(file)
        }
    }

    fun add(name: String, role: String, nonGoals: List<String>, expectedOutput: String, requiredCapability: String, requiresHumanCheckpoint: Boolean): RoleCard {
        val c = RoleCard(
            UUID.randomUUID().toString(), name.trim().take(60), role.trim().take(2000),
            nonGoals.map { it.trim() }.filter { it.isNotEmpty() }.take(20),
            expectedOutput.trim().take(2000), requiredCapability.trim().take(60), requiresHumanCheckpoint
        )
        save(load() + c)
        return c
    }

    fun update(id: String, change: (RoleCard) -> RoleCard) =
        save(load().map { if (it.id == id) change(it) else it })

    fun remove(id: String) = save(load().filterNot { it.id == id })

    /** يعيد البطاقات الافتراضية الأربع (لمن حذفها بالخطأ). */
    fun resetToDefaults() = save(RoleCardDefaults.BUILT_IN)
}

// ---------- مخزن الطابور ----------
class TeamQueueStore(private val ctx: Context) {
    private val file get() = File(ctx.filesDir, "team_queue.json")

    /** مؤشر round-robin في الذاكرة: آخر وكيل أُسندت إليه مهمة. */
    var lastPickedAgentId: String = ""

    /** سقف التزامن لكل وكيل (قابل للتعديل من لوحة التحكم). */
    var maxConcurrentPerAgent: Int = DEFAULT_MAX_CONCURRENT

    fun load(): List<QueuedTask> = runCatching {
        if (!file.exists()) emptyList() else {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { QueuedTask.fromJson(arr.getJSONObject(it)) }
        }
    }.getOrDefault(emptyList())

    fun save(list: List<QueuedTask>) {
        runCatching {
            val tmp = File(ctx.filesDir, "team_queue.json.tmp")
            tmp.writeText(JSONArray(list.take(200).map { it.toJson() }).toString())
            tmp.renameTo(file)
        }
    }

    fun update(id: String, change: (QueuedTask) -> QueuedTask) {
        val now = System.currentTimeMillis()
        save(load().map { if (it.id == id) change(it).copy(updatedAtMs = now) else it })
    }

    fun remove(id: String) = save(load().filterNot { it.id == id })

    fun find(id: String): QueuedTask? = load().firstOrNull { it.id == id }

    // ---------- الإدخال مع كشف الدورات ----------
    /**
     * يُدخل مهمة جديدة. يرفض بخطأ واضح إن كانت اعتمادياتها تُغلق دورة
     * (مثلاً: أ تعتمد على ب، وب تعتمد على أ). المهام عالية المخاطر أو
     * المعلَّمة بنقطة تفتيش بشرية تدخل بحالة WAITING_APPROVAL ولا تُرسَل
     * تلقائياً أبداً.
     */
    fun enqueue(task: QueuedTask): QueuedTask {
        val all = load().associateBy { it.id } + (task.id to task)
        if (hasCycle(task.id, all)) {
            throw IllegalArgumentException(
                "دورة اعتماديات: المهمة «${task.title}» تعتمد (مباشرة أو عبر وسيط) على نفسها — راجع قائمة dependsOn"
            )
        }
        val stored = task.copy(
            status = if (task.needsApproval) TaskStatus.WAITING_APPROVAL else TaskStatus.QUEUED,
            createdAtMs = System.currentTimeMillis(), updatedAtMs = System.currentTimeMillis()
        )
        save(load() + stored)
        return stored
    }

    /** يبني مهمة جديدة بمعرّف فريد ويُدخلها. */
    fun enqueueNew(
        type: TaskType, title: String, payload: String, priority: Int = 3,
        deadlineMs: Long = 0L, dependsOn: List<String> = emptyList(),
        requiredCapability: String = "", maxAttempts: Int = 3,
        timeoutMs: Long = 600_000L, rateLimitPerMin: Int = 0,
        costEstimateUsd: Double = 0.0, expectedOutput: String = "",
        requiresHumanCheckpoint: Boolean = false, roleCardId: String = ""
    ): QueuedTask = enqueue(
        QueuedTask(
            id = UUID.randomUUID().toString(), type = type, title = title.trim().take(200),
            payload = payload.trim().take(8000), priority = priority.coerceIn(1, 5),
            deadlineMs = deadlineMs, dependsOn = dependsOn.distinct().take(20),
            requiredCapability = requiredCapability.trim().take(60),
            maxAttempts = maxAttempts.coerceIn(1, 10), timeoutMs = timeoutMs,
            rateLimitPerMin = rateLimitPerMin.coerceAtLeast(0),
            costEstimateUsd = costEstimateUsd.coerceAtLeast(0.0),
            expectedOutput = expectedOutput.trim().take(2000),
            requiresHumanCheckpoint = requiresHumanCheckpoint, roleCardId = roleCardId
        )
    )

    private fun hasCycle(startId: String, all: Map<String, QueuedTask>): Boolean {
        // بحث عمق أول من startId عبر dependsOn؛ الوصول إلى startId نفسه = دورة.
        val visiting = HashSet<String>()
        val done = HashSet<String>()
        fun visit(id: String): Boolean {
            if (id == startId && visiting.isNotEmpty()) return true
            if (id in done || id in visiting) return false
            visiting += id
            val deps = all[id]?.dependsOn ?: emptyList()
            for (d in deps) {
                if (d == startId) return true
                if (visit(d)) return true
            }
            visiting -= id
            done += id
            return false
        }
        return visit(startId)
    }

    // ---------- الجاهزية والإرسال ----------
    /** مهام QUEUED جاهزة: موعد إعادة المحاولة حلّ، وكل اعتمادياتها DONE. */
    fun readyTasks(now: Long = System.currentTimeMillis()): List<QueuedTask> {
        val all = load().associateBy { it.id }
        return load().filter { t ->
            t.status == TaskStatus.QUEUED && t.nextAttemptAtMs <= now &&
                t.dependsOn.all { depId -> all[depId]?.status == TaskStatus.DONE }
        }.sortedWith(compareByDescending<QueuedTask> { it.priority }.thenBy { it.createdAtMs })
    }

    /** عدد المهام الجارية لكل وكيل (للوحة التحكم وسقف التزامن). */
    fun runningByAgent(): Map<String, Int> =
        load().filter { it.status == TaskStatus.RUNNING }
            .groupingBy { it.assignee }.eachCount()

    fun summary(): Map<TaskStatus, Int> =
        load().groupingBy { it.status }.eachCount()

    /** هل تطابق قدرة الوكيل المطلوبة؟ فارغة = أي وكيل. */
    fun agentMatchesCapability(agent: AgentConfig, capability: String): Boolean {
        val c = capability.trim().lowercase()
        if (c.isEmpty()) return true
        return when (c) {
            "research", "بحث" -> true
            "coding", "code", "برمجة", "كود" -> !agent.provider.manual
            "review", "critic", "مراجعة", "نقد" ->
                agent.provider == Provider.CLAUDE || agent.provider == Provider.OPENAI ||
                    agent.provider == Provider.GEMINI
            "vision", "images", "صور" -> agent.provider.vision
            "planning", "plan", "تخطيط" ->
                agent.provider == Provider.CLAUDE || agent.provider == Provider.OPENAI ||
                    agent.provider == Provider.GEMINI || agent.provider == Provider.GROQ
            else -> agent.model.lowercase().contains(c) ||
                agent.provider.name.lowercase().contains(c) ||
                agent.name.lowercase().contains(c)
        }
    }

    /**
     * يختار المهمة الجاهزة الأعلى أولوية ويُسندها إلى وكيل مؤهل:
     * قدرة مطابقة + سقف إنفاق (مدفوع يُستبعد عند بلوغ السقف — نفس
     * منطق BudgetGate.allows في Orchestrator و Pool) + سقف تزامن
     * (افتراضياً مهمتان لكل وكيل). التوزيع round-robin فوق المؤهلين:
     * الأقل عبئاً أولاً، ثم التالي بعد آخر وكيل مُسند.
     * يرجع (المهمة، الوكيل) أو null إن لم يوجد جاهز/مؤهل.
     */
    fun dispatch(agents: List<AgentConfig>, now: Long = System.currentTimeMillis()): Pair<QueuedTask, AgentConfig>? {
        val ready = readyTasks(now)
        if (ready.isEmpty()) return null
        val running = runningByAgent()
        val enabled = agents.filter { it.enabled }
        for (task in ready) {
            val eligible = enabled.filter { a ->
                agentMatchesCapability(a, task.requiredCapability) &&
                    BudgetGate.allows(a) &&
                    (running[a.id] ?: 0) < maxConcurrentPerAgent
            }
            if (eligible.isEmpty()) continue
            // round-robin: الأقل مهاماً جارية أولاً، ثم من يلي آخر وكيل مُسند.
            val ordered = eligible.sortedWith(
                compareBy<AgentConfig> { running[it.id] ?: 0 }
                    .thenBy {
                        val idx = eligible.indexOfFirst { e -> e.id == lastPickedAgentId }
                        val pos = eligible.indexOf(it)
                        if (idx < 0) pos else (pos - idx - 1 + eligible.size) % eligible.size
                    }
            )
            val agent = ordered.first()
            lastPickedAgentId = agent.id
            val started = task.copy(
                status = TaskStatus.RUNNING, assignee = agent.id,
                startedAtMs = now, lastHeartbeatMs = now, error = ""
            )
            save(load().map { if (it.id == task.id) started else it })
            return started to agent
        }
        return null
    }

    // ---------- دورة حياة المهمة ----------
    fun heartbeat(id: String, now: Long = System.currentTimeMillis()) {
        update(id) { it.copy(lastHeartbeatMs = now) }
    }

    /**
     * يعلّم STUCK كل مهمة RUNNING بلا نبض منذ أكثر من STUCK_AFTER_MS.
     * يُستدعى من تحديث لوحة التحكم ومن TeamRunWorker.
     */
    fun checkStuck(now: Long = System.currentTimeMillis()): List<QueuedTask> {
        val stuck = load().filter {
            it.status == TaskStatus.RUNNING && now - it.lastHeartbeatMs > STUCK_AFTER_MS
        }
        if (stuck.isEmpty()) return emptyList()
        val ids = stuck.map { it.id }.toSet()
        save(load().map {
            if (it.id in ids) it.copy(status = TaskStatus.STUCK, updatedAtMs = now) else it
        })
        return stuck
    }

    /** فشل محاولة: تراجع أسّي (30ث ×2، سقف 10 دقائق) حتى maxAttempts ثم FAILED. */
    fun fail(id: String, error: String, now: Long = System.currentTimeMillis()) {
        update(id) { t ->
            val attempts = t.attempts + 1
            if (attempts >= t.maxAttempts) {
                t.copy(status = TaskStatus.FAILED, attempts = attempts, error = error.take(300))
            } else {
                val backoff = min(BACKOFF_BASE_MS * (1L shl (attempts - 1)), BACKOFF_CAP_MS)
                t.copy(
                    status = TaskStatus.QUEUED, attempts = attempts,
                    nextAttemptAtMs = now + backoff, error = error.take(300)
                )
            }
        }
    }

    fun complete(id: String) {
        update(id) { it.copy(status = TaskStatus.DONE, error = "") }
    }

    fun pause(id: String) {
        update(id) { if (it.status == TaskStatus.RUNNING || it.status == TaskStatus.STUCK) it.copy(status = TaskStatus.PAUSED) else it }
    }

    fun resumePaused(id: String) {
        update(id) { if (it.status == TaskStatus.PAUSED) it.copy(status = TaskStatus.QUEUED, nextAttemptAtMs = 0L) else it }
    }

    /** إعادة إسناد مهمة عالقة إلى وكيل آخر مؤهل (تعود QUEUED بنبض جديد). */
    fun reassign(id: String, newAgentId: String, now: Long = System.currentTimeMillis()) {
        update(id) {
            if (it.status == TaskStatus.STUCK || it.status == TaskStatus.PAUSED)
                it.copy(status = TaskStatus.QUEUED, assignee = newAgentId, lastHeartbeatMs = now, nextAttemptAtMs = 0L)
            else it
        }
    }

    /** تصعيد: تُسجَّل كعالقة مصعّدة وتظهر في لوحة التحكم للتدخل البشري. */
    fun escalate(id: String) {
        update(id) { it.copy(escalated = true) }
    }

    /** موافقة بشرية: مهمة بانتظار الموافقة تصبح QUEUED وجاهزة للإرسال. */
    fun approve(id: String) {
        update(id) { if (it.status == TaskStatus.WAITING_APPROVAL) it.copy(status = TaskStatus.QUEUED) else it }
    }

    /** رفض بشري: المهمة لا تُرسَل أبداً وتُعلَّم FAILED مع السبب. */
    fun reject(id: String, reason: String = "") {
        update(id) {
            if (it.status == TaskStatus.WAITING_APPROVAL)
                it.copy(status = TaskStatus.FAILED, error = (reason.ifBlank { "رفضها المشغّل" }).take(300))
            else it
        }
    }

    companion object {
        const val STUCK_AFTER_MS = 120_000L // مهمة بلا نبض 120 ثانية = عالقة
        const val BACKOFF_BASE_MS = 30_000L // 30 ثانية
        const val BACKOFF_CAP_MS = 600_000L // سقف 10 دقائق
        const val DEFAULT_MAX_CONCURRENT = 2
    }
}
