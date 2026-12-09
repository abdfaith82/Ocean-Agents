package com.abd.oceanagents

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Divider
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * لوحة تحكم المشغّل — المرحلة 1 (Ocean Agents v1.1).
 *
 * تعرض ما يجري في الطابور: الجارية (الوكيل + المنقضي + عمر النبض)،
 * العالقة مع أزرار إيقاف/إعادة إسناد/تصعيد، المنتظرة مع الأولوية،
 * المكتملة/الفاشلة، إنفاق اليوم مقابل سقف BudgetGate، وحمولة كل وكيل
 * (جارية مقابل السقف). فيها أيضاً إضافة مهام وبطاقات أدوار، وموافقة
 * بشرية للمهام عالية المخاطر قبل أي إرسال.
 *
 * الحالة في كائن مستقل (TeamDashboardState) يقرأ مخزن الطابور مباشرة،
 * فلا حاجة لإعادة كتابة RelayViewModel.
 */

class TeamDashboardState(ctx: Context) {
    val queue = TeamQueueStore(ctx)
    private val roleStore = RoleCardStore(ctx)

    var tasks by mutableStateOf(emptyList<QueuedTask>())
        private set
    var roleCards by mutableStateOf(emptyList<RoleCard>())
        private set
    var lastStuckCount by mutableStateOf(0)
        private set
    var notice by mutableStateOf("")
        private set

    fun refresh() {
        val stuck = queue.checkStuck()
        lastStuckCount = stuck.size
        tasks = queue.load()
        roleCards = roleStore.load()
    }

    fun showNotice(msg: String) { notice = msg }

    fun enqueue(
        type: TaskType, title: String, payload: String, priority: Int,
        dependsOn: List<String>, requiredCapability: String, expectedOutput: String,
        requiresHumanCheckpoint: Boolean, roleCardId: String
    ) {
        try {
            val t = queue.enqueueNew(
                type = type, title = title, payload = payload, priority = priority,
                dependsOn = dependsOn, requiredCapability = requiredCapability,
                expectedOutput = expectedOutput,
                requiresHumanCheckpoint = requiresHumanCheckpoint, roleCardId = roleCardId
            )
            notice = if (t.status == TaskStatus.WAITING_APPROVAL)
                "أُضيفت «${t.title}» — بانتظار موافقة بشرية قبل الإرسال"
            else "أُضيفت «${t.title}» إلى الطابور"
            refresh()
        } catch (e: IllegalArgumentException) {
            notice = "❌ ${e.message}"
        }
    }

    /** يرسل أعلى مهمة جاهزة إلى وكيل مؤهل (قدرة + سقف إنفاق + سقف تزامن). */
    fun dispatchNext(agents: List<AgentConfig>) {
        val res = queue.dispatch(agents)
        if (res != null) {
            notice = "▶️ أُسندت «${res.first.title}» إلى ${res.second.name}"
        } else {
            val ready = queue.readyTasks()
            notice = if (ready.isEmpty()) "لا توجد مهام جاهزة للإرسال (تحقق من الاعتماديات والموافقات)"
            else "لا يوجد وكيل مؤهل متاح الآن (قدرة/سقف إنفاق/تزامن) — جرّب لاحقاً"
        }
        refresh()
    }

    fun heartbeat(id: String) { queue.heartbeat(id); refresh() }
    fun complete(id: String) { queue.complete(id); notice = "✅ اكتملت المهمة"; refresh() }
    fun pause(id: String) { queue.pause(id); notice = "⏸ أُوقفت المهمة"; refresh() }
    fun resumePaused(id: String) { queue.resumePaused(id); notice = "▶️ عادت المهمة إلى الطابور"; refresh() }
    fun escalate(id: String) { queue.escalate(id); notice = "🚨 صُعّدت المهمة — تظهر كعالقة مصعّدة"; refresh() }
    fun approve(id: String) { queue.approve(id); notice = "✅ وافق المشغّل — المهمة في الطابور"; refresh() }
    fun reject(id: String) { queue.reject(id); notice = "❌ رفض المشغّل المهمة"; refresh() }

    fun reassignTo(id: String, newAgentId: String, newAgentName: String) {
        queue.reassign(id, newAgentId)
        notice = "↪️ أُعيد إسناد المهمة إلى $newAgentName"
        refresh()
    }

    fun removeTask(id: String) { queue.remove(id); refresh() }

    fun addRole(name: String, role: String, nonGoals: List<String>, expectedOutput: String, requiredCapability: String, requiresHumanCheckpoint: Boolean) {
        roleStore.add(name, role, nonGoals, expectedOutput, requiredCapability, requiresHumanCheckpoint)
        notice = "✅ أُضيفت بطاقة الدور «$name»"
        refresh()
    }

    fun updateRole(id: String, name: String, role: String, nonGoals: List<String>, expectedOutput: String, requiredCapability: String, requiresHumanCheckpoint: Boolean) {
        roleStore.update(id) {
            it.copy(
                name = name.trim().take(60), role = role.trim().take(2000),
                nonGoals = nonGoals.map { n -> n.trim() }.filter { it.isNotEmpty() }.take(20),
                expectedOutput = expectedOutput.trim().take(2000),
                requiredCapability = requiredCapability.trim().take(60),
                requiresHumanCheckpoint = requiresHumanCheckpoint
            )
        }
        notice = "✅ حُدّثت بطاقة الدور"
        refresh()
    }

    fun removeRole(id: String) { roleStore.remove(id); refresh() }
    fun resetRoles() { roleStore.resetToDefaults(); notice = "↩️ أُعيدت بطاقات الأدوار الافتراضية"; refresh() }
}

private fun fmtDur(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "$s ث"
        s < 3600 -> "${s / 60} د ${s % 60} ث"
        else -> "${s / 3600} س ${(s % 3600) / 60} د"
    }
}

private fun typeLabel(t: TaskType): String = when (t) {
    TaskType.GENERAL -> "عامة"
    TaskType.RESEARCH -> "بحث"
    TaskType.CODING -> "برمجة"
    TaskType.CODING_REVIEW -> "مراجعة كود"
    TaskType.DEPLOY -> "نشر"
}

private fun statusLabel(s: TaskStatus): String = when (s) {
    TaskStatus.QUEUED -> "في الانتظار"
    TaskStatus.RUNNING -> "جارية"
    TaskStatus.STUCK -> "عالقة"
    TaskStatus.PAUSED -> "موقوفة"
    TaskStatus.DONE -> "مكتملة"
    TaskStatus.FAILED -> "فاشلة"
    TaskStatus.WAITING_APPROVAL -> "بانتظار موافقة بشرية"
}

@Composable
fun TeamDashboardTab(vm: RelayViewModel) {
    val appCtx = LocalContext.current
    val state = remember { TeamDashboardState(appCtx) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    // تحديث دوري: فحص العالقين كل 30 ثانية أثناء فتح اللوحة.
    LaunchedEffect(Unit) {
        state.refresh()
        while (true) {
            delay(30_000)
            state.refresh()
            now = System.currentTimeMillis()
        }
    }
    val tasks = state.tasks
    val agents = vm.agents
    val runningByAgent = tasks.filter { it.status == TaskStatus.RUNNING }
        .groupingBy { it.assignee }.eachCount()
    val counts = tasks.groupingBy { it.status }.eachCount()
    val spent = vm.spentTodayUsd()
    val cap = vm.budgetCap
    val capReached = BudgetGate.capReached()
    val agentName: (String) -> String = { id -> agents.firstOrNull { it.id == id }?.name ?: id.take(8) }

    fun reassignStuck(t: QueuedTask) {
        val other = agents.firstOrNull { a ->
            a.enabled && a.id != t.assignee &&
                state.queue.agentMatchesCapability(a, t.requiredCapability) && BudgetGate.allows(a)
        }
        if (other != null) state.reassignTo(t.id, other.id, other.name)
        else state.showNotice("لا يوجد وكيل بديل مؤهل لهذه المهمة")
    }

    // حقول إضافة مهمة
    var newTitle by remember { mutableStateOf("") }
    var newPayload by remember { mutableStateOf("") }
    var newType by remember { mutableStateOf(TaskType.GENERAL) }
    var newPriority by remember { mutableStateOf(3) }
    var newCapability by remember { mutableStateOf("") }
    var newExpected by remember { mutableStateOf("") }
    var newCheckpoint by remember { mutableStateOf(false) }
    var newDeps by remember { mutableStateOf("") }
    var newRoleId by remember { mutableStateOf("") }
    // حقول بطاقة دور
    var roleName by remember { mutableStateOf("") }
    var roleText by remember { mutableStateOf("") }
    var roleNonGoals by remember { mutableStateOf("") }
    var roleExpected by remember { mutableStateOf("") }
    var roleCapability by remember { mutableStateOf("") }
    var roleCheckpoint by remember { mutableStateOf(false) }
    var editingRoleId by remember { mutableStateOf("") }

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(tr("لوحة تحكم الفريق"), style = MaterialTheme.typography.titleMedium)
            Text(
                tr("طابور دائم يبقى بعد إعادة التشغيل: اعتماديات، توجيه بالقدرة، نبض قلب وكشف تعليق، وسقف إنفاق."),
                style = MaterialTheme.typography.bodySmall
            )
            if (state.notice.isNotEmpty()) Text(state.notice, style = MaterialTheme.typography.bodySmall)
        }
        // الملخص + الإنفاق
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(tr("الملخص"), style = MaterialTheme.typography.titleSmall)
                    Text(
                        "جارية: ${counts[TaskStatus.RUNNING] ?: 0} • في الانتظار: ${counts[TaskStatus.QUEUED] ?: 0} • " +
                            "عالقة: ${counts[TaskStatus.STUCK] ?: 0} • بانتظار موافقة: ${counts[TaskStatus.WAITING_APPROVAL] ?: 0} • " +
                            "موقوفة: ${counts[TaskStatus.PAUSED] ?: 0} • مكتملة: ${counts[TaskStatus.DONE] ?: 0} • فاشلة: ${counts[TaskStatus.FAILED] ?: 0}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        if (cap > 0) trf("إنفاق اليوم: $%s من سقف $%s", "%.2f".format(spent), "%.2f".format(cap))
                        else trf("إنفاق اليوم: $%s (بلا سقف)", "%.2f".format(spent)),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (capReached) Text(
                        tr("💰 بلغت سقف الإنفاق اليومي — الإرسال للمزوّدات المجانية فقط"),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (state.lastStuckCount > 0) Text(
                        trf("⚠️ %s مهمة عالقة جديدة منذ آخر فحص", state.lastStuckCount),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { state.dispatchNext(agents) }) { Text(tr("إرسال المهمة التالية")) }
                        OutlinedButton(onClick = { state.refresh(); now = System.currentTimeMillis() }) { Text(tr("تحديث")) }
                    }
                }
            }
        }
        // حمولة الوكلاء
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(tr("حمولة الوكلاء (جارية / السقف)"), style = MaterialTheme.typography.titleSmall)
                    if (agents.isEmpty()) {
                        Text(tr("لا يوجد وكلاء — أضف وكيلاً من تبويب الوكلاء أولاً."), style = MaterialTheme.typography.bodySmall)
                    }
                    agents.forEach { a ->
                        val n = runningByAgent[a.id] ?: 0
                        Text(
                            "• ${a.name} (${a.provider.label}): $n / ${state.queue.maxConcurrentPerAgent}" +
                                if (!a.enabled) tr(" — معطّل") else "",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
        // بانتظار موافقة بشرية
        val waiting = tasks.filter { it.status == TaskStatus.WAITING_APPROVAL }
        if (waiting.isNotEmpty()) {
            item { Text(tr("⏳ بانتظار موافقة بشرية — لن تُرسَل تلقائياً"), style = MaterialTheme.typography.titleSmall) }
            items(waiting, key = { "w" + it.id }) { t ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(t.title, style = MaterialTheme.typography.titleSmall)
                        Text("${typeLabel(t.type)} • ${tr("الأولوية")}: ${t.priority}", style = MaterialTheme.typography.bodySmall)
                        if (t.expectedOutput.isNotBlank()) Text(trf("المخرجات المتوقعة: %s", t.expectedOutput), style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { state.approve(t.id) }) { Text(tr("موافقة")) }
                            OutlinedButton(onClick = { state.reject(t.id) }) { Text(tr("رفض")) }
                        }
                    }
                }
            }
        }
        // الجارية
        val running = tasks.filter { it.status == TaskStatus.RUNNING }
        if (running.isNotEmpty()) {
            item { Text(tr("▶️ المهام الجارية"), style = MaterialTheme.typography.titleSmall) }
            items(running, key = { "r" + it.id }) { t ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(t.title, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "الوكيل: ${agentName(t.assignee)} • المنقضي: ${fmtDur(now - t.startedAtMs)} • " +
                                "عمر النبض: ${fmtDur(now - t.lastHeartbeatMs)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { state.heartbeat(t.id) }) { Text(tr("نبض")) }
                            OutlinedButton(onClick = { state.pause(t.id) }) { Text(tr("إيقاف مؤقت")) }
                            Button(onClick = { state.complete(t.id) }) { Text(tr("إكمال ✓")) }
                        }
                    }
                }
            }
        }
        // العالقة
        val stuck = tasks.filter { it.status == TaskStatus.STUCK }
        if (stuck.isNotEmpty()) {
            item { Text(tr("⚠️ المهام العالقة (بلا نبض > 120 ثانية)"), style = MaterialTheme.typography.titleSmall) }
            items(stuck, key = { "s" + it.id }) { t ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(t.title, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "الوكيل: ${agentName(t.assignee)} • بلا نبض منذ: ${fmtDur(now - t.lastHeartbeatMs)}" +
                                if (t.escalated) tr(" • 🚨 مصعّدة") else "" +
                                if (t.error.isNotBlank()) " • ${t.error}" else "",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { state.pause(t.id) }) { Text(tr("إيقاف")) }
                            OutlinedButton(onClick = { reassignStuck(t) }) { Text(tr("إعادة إسناد")) }
                            OutlinedButton(onClick = { state.escalate(t.id) }) { Text(tr("تصعيد")) }
                        }
                    }
                }
            }
        }
        // المنتظرة
        val queued = tasks.filter { it.status == TaskStatus.QUEUED || it.status == TaskStatus.PAUSED }
        if (queued.isNotEmpty()) {
            item { Text(tr("📋 المهام المنتظرة"), style = MaterialTheme.typography.titleSmall) }
            items(queued, key = { "q" + it.id }) { t ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(t.title, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${typeLabel(t.type)} • ${tr("الأولوية")}: ${t.priority} • ${statusLabel(t.status)}" +
                                if (t.requiredCapability.isNotBlank()) " • ${tr("القدرة")}: ${t.requiredCapability}" else "" +
                                if (t.dependsOn.isNotEmpty()) " • ${tr("تعتمد على")}: ${t.dependsOn.size}" else "" +
                                if (t.attempts > 0) " • ${tr("محاولات")}: ${t.attempts}/${t.maxAttempts}" else "",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (t.status == TaskStatus.PAUSED) {
                                OutlinedButton(onClick = { state.resumePaused(t.id) }) { Text(tr("استئناف")) }
                            }
                            TextButton(onClick = { state.removeTask(t.id) }) { Text(tr("حذف")) }
                        }
                    }
                }
            }
        }
        // المكتملة / الفاشلة (آخر 10)
        val finished = tasks.filter { it.status == TaskStatus.DONE || it.status == TaskStatus.FAILED }
            .sortedByDescending { it.updatedAtMs }.take(10)
        if (finished.isNotEmpty()) {
            item { Text(tr("🏁 المكتملة والفاشلة (آخر 10)"), style = MaterialTheme.typography.titleSmall) }
            items(finished, key = { "f" + it.id }) { t ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(t.title, style = MaterialTheme.typography.titleSmall)
                        Text(
                            statusLabel(t.status) + if (t.error.isNotBlank()) " — ${t.error}" else "",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
        // إضافة مهمة
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("➕ إضافة مهمة إلى الطابور"), style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(newTitle, { newTitle = it }, label = { Text(tr("عنوان المهمة")) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(newPayload, { newPayload = it }, label = { Text(tr("تفاصيل المهمة")) },
                        modifier = Modifier.fillMaxWidth(), minLines = 2)
                    Text(tr("النوع"), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TaskType.values().forEach { ty ->
                            FilterChip(selected = newType == ty, onClick = { newType = ty }, label = { Text(typeLabel(ty)) })
                        }
                    }
                    Text(tr("الأولوية (5 = الأعلى)"), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..5).forEach { p ->
                            FilterChip(selected = newPriority == p, onClick = { newPriority = p }, label = { Text("$p") })
                        }
                    }
                    OutlinedTextField(newCapability, { newCapability = it },
                        label = { Text(tr("القدرة المطلوبة (بحث/برمجة/مراجعة/رؤية — فارغ = أي وكيل)")) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(newExpected, { newExpected = it },
                        label = { Text(tr("المخرجات المتوقعة (عقد المهمة)")) },
                        modifier = Modifier.fillMaxWidth(), minLines = 2)
                    OutlinedTextField(newDeps, { newDeps = it },
                        label = { Text(tr("تعتمد على (معرّفات مفصولة بفواصل — اتركها فارغة بلا اعتماديات)")) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(newCheckpoint, { newCheckpoint = it })
                        Spacer(Modifier.width(8.dp))
                        Text(tr("تتطلب موافقة بشرية قبل الإرسال"), style = MaterialTheme.typography.bodySmall)
                    }
                    Button(
                        onClick = {
                            state.enqueue(
                                type = newType, title = newTitle, payload = newPayload,
                                priority = newPriority,
                                dependsOn = newDeps.split(",", "،").map { it.trim() }.filter { it.isNotEmpty() },
                                requiredCapability = newCapability, expectedOutput = newExpected,
                                requiresHumanCheckpoint = newCheckpoint, roleCardId = newRoleId
                            )
                            newTitle = ""; newPayload = ""; newDeps = ""; newExpected = ""
                        },
                        enabled = newTitle.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(tr("إضافة إلى الطابور")) }
                    Text(
                        tr("تنبيه: مهمة تعتمد على معرّف غير موجود لن تُرسَل حتى يكتمل ذلك المعرّف. أنواع «مراجعة كود» و«نشر» تتطلب موافقة بشرية دائماً."),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        // بطاقات الأدوار
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("🎭 بطاقات الأدوار"), style = MaterialTheme.typography.titleSmall)
                    Text(
                        tr("دور حاد + ما لا يفعله (non-goals) + عقد مخرجات. تُستخدم قدرة البطاقة عند توجيه المهام."),
                        style = MaterialTheme.typography.bodySmall
                    )
                    state.roleCards.forEach { c ->
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(c.name, style = MaterialTheme.typography.titleSmall)
                            Text(c.role, style = MaterialTheme.typography.bodySmall)
                            if (c.nonGoals.isNotEmpty()) {
                                Text(tr("لا يفعل: ") + c.nonGoals.joinToString("؛ "), style = MaterialTheme.typography.bodySmall)
                            }
                            if (c.expectedOutput.isNotBlank()) {
                                Text(tr("المخرجات: ") + c.expectedOutput, style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                (if (c.requiredCapability.isNotBlank()) tr("القدرة: ") + c.requiredCapability + " • " else "") +
                                    if (c.requiresHumanCheckpoint) tr("يتطلب موافقة بشرية") else tr("بلا موافقة بشرية"),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = {
                                    editingRoleId = c.id
                                    roleName = c.name; roleText = c.role
                                    roleNonGoals = c.nonGoals.joinToString("، ")
                                    roleExpected = c.expectedOutput
                                    roleCapability = c.requiredCapability
                                    roleCheckpoint = c.requiresHumanCheckpoint
                                }) { Text(tr("تعديل")) }
                                TextButton(onClick = { state.removeRole(c.id) }) { Text(tr("حذف")) }
                            }
                            Divider()
                        }
                    }
                    OutlinedTextField(roleName, { roleName = it }, label = { Text(tr("اسم الدور")) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(roleText, { roleText = it }, label = { Text(tr("وصف الدور الحاد")) },
                        modifier = Modifier.fillMaxWidth(), minLines = 2)
                    OutlinedTextField(roleNonGoals, { roleNonGoals = it },
                        label = { Text(tr("ما لا يفعله (مفصولة بفواصل)")) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(roleExpected, { roleExpected = it },
                        label = { Text(tr("عقد المخرجات المتوقعة")) },
                        modifier = Modifier.fillMaxWidth(), minLines = 2)
                    OutlinedTextField(roleCapability, { roleCapability = it },
                        label = { Text(tr("القدرة المطلوبة (بحث/برمجة/مراجعة…)")) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(roleCheckpoint, { roleCheckpoint = it })
                        Spacer(Modifier.width(8.dp))
                        Text(tr("يتطلب موافقة بشرية"), style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val ng = roleNonGoals.split(",", "،").map { it.trim() }.filter { it.isNotEmpty() }
                                if (editingRoleId.isNotEmpty()) {
                                    state.updateRole(editingRoleId, roleName, roleText, ng, roleExpected, roleCapability, roleCheckpoint)
                                    editingRoleId = ""
                                } else {
                                    state.addRole(roleName, roleText, ng, roleExpected, roleCapability, roleCheckpoint)
                                }
                                roleName = ""; roleText = ""; roleNonGoals = ""; roleExpected = ""; roleCapability = ""
                            },
                            enabled = roleName.isNotBlank() && roleText.isNotBlank()
                        ) { Text(if (editingRoleId.isNotEmpty()) tr("حفظ التعديل") else tr("إضافة دور")) }
                        OutlinedButton(onClick = { state.resetRoles() }) { Text(tr("استعادة الافتراضية")) }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}
