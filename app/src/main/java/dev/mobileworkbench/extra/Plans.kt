package dev.mobileworkbench.extra

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.edit
import androidx.work.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import dev.mobileworkbench.workspace.Workspaces
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

internal enum class Trigger(val label: String) {
    DELAY("한 번"), INTERVAL("반복"), CHARGING("충전할 때")
}

internal data class Plan(
    val project: String,
    val skill: String = "",
    val trigger: Trigger = Trigger.DELAY,
    val minutes: Int = 0,
    val limit: Int = 1,
    val battery: Boolean = true,
    val network: Boolean = false,
    val id: String = UUID.randomUUID().toString(),
    val generation: Int = 0,
    val paused: Boolean = false,
    val count: Int = 0,
    val lastSuccess: Boolean = false,
    val history: List<String> = emptyList()
) {
    init {
        require(skill.isEmpty() || safeSkillName(skill))
        require(limit in 1..100 && count in 0..limit)
        require(if (trigger == Trigger.INTERVAL) minutes in 15..10080 else limit == 1 && minutes in 0..10080)
        require(UUID.fromString(id).toString() == id)
    }
    val done get() = count >= limit
    val active get() = !paused && !done
    val label get() = if (skill.isEmpty()) "변경 파일 확인" else "/$skill 실행 알림"
    val schedule get() = when (trigger) {
        Trigger.INTERVAL -> "$minutes" + "분 간격"
        Trigger.CHARGING -> "충전 상태에서 1회"
        Trigger.DELAY -> if (minutes == 0) "가능한 즉시" else "$minutes" + "분 후 1회"
    }
    fun toJson(): JSONObject = JSONObject().put("id", id).put("project", project)
        .put("skill", skill).put("trigger", trigger.name).put("minutes", minutes)
        .put("limit", limit).put("battery", battery).put("network", network)
        .put("generation", generation).put("paused", paused).put("count", count)
        .put("lastSuccess", lastSuccess).put("history", JSONArray(history))

    companion object {
        fun parse(row: JSONObject): Plan {
            val log = row.getJSONArray("history")
            return Plan(row.getString("project"), row.getString("skill"), Trigger.valueOf(row.getString("trigger")),
                row.getInt("minutes"), row.getInt("limit"), row.getBoolean("battery"), row.getBoolean("network"),
                row.getString("id"), row.getInt("generation"), row.getBoolean("paused"), row.getInt("count"),
                row.getBoolean("lastSuccess"), List(log.length()) { log.getString(it) })
        }
    }
}

internal object Plans {
    const val TAG = "dev.mobileworkbench.plans"
    val lock = Mutex()
    fun prefs(ctx: Context) = ctx.getSharedPreferences(TAG, Context.MODE_PRIVATE)

    @Synchronized fun list(ctx: Context) = prefs(ctx).all.values.filterIsInstance<String>().mapNotNull {
        runCatching { Plan.parse(JSONObject(it)) }.getOrNull()
    }

    private fun store(ctx: Context, plan: Plan) =
        prefs(ctx).edit { putString(plan.id, plan.toJson().toString()) }

    private fun token(p: Plan) = p.id + ":" + p.generation

    @Synchronized fun schedule(ctx: Context, plan: Plan) {
        val existing = list(ctx).firstOrNull { it.id == plan.id }
        require(existing == null || (existing.generation == plan.generation && !existing.active))
        val next = if (existing == null) plan else existing.copy(paused = false, generation = existing.generation + 1,
            count = if (existing.done) 0 else existing.count, lastSuccess = false)
        require(next.active)
        val wm = WorkManager.getInstance(ctx)
        val data = workDataOf("id" to next.id, "version" to next.generation)
        val constraints = Constraints.Builder().setRequiresBatteryNotLow(next.battery)
            .setRequiredNetworkType(if (next.network) NetworkType.UNMETERED else NetworkType.NOT_REQUIRED)
            .setRequiresCharging(next.trigger == Trigger.CHARGING).build()
        val tag = token(next)
        store(ctx, next)
        try {
            if (next.trigger == Trigger.INTERVAL) {
                val work = PeriodicWorkRequestBuilder<CheckWorker>(next.minutes.toLong(), TimeUnit.MINUTES)
                    .setConstraints(constraints).setInitialDelay(next.minutes.toLong(), TimeUnit.MINUTES)
                    .setInputData(data).addTag(TAG).addTag(tag).build()
                wm.enqueueUniquePeriodicWork(tag, ExistingPeriodicWorkPolicy.KEEP, work)
            } else {
                val work = OneTimeWorkRequestBuilder<CheckWorker>().setConstraints(constraints)
                    .setInitialDelay(next.minutes.toLong(), TimeUnit.MINUTES).setInputData(data).addTag(TAG).addTag(tag).build()
                wm.enqueueUniqueWork(tag, ExistingWorkPolicy.KEEP, work)
            }
        } catch (e: Exception) {
            store(ctx, next.copy(paused = true))
            throw e
        }
    }

    @Synchronized fun pause(ctx: Context, target: Plan) {
        val live = list(ctx).firstOrNull { target.id == it.id && it.active } ?: return
        store(ctx, live.copy(paused = true, generation = live.generation + 1))
        WorkManager.getInstance(ctx).cancelAllWorkByTag(token(live))
    }
    @Synchronized fun pauseAll(ctx: Context) {
        list(ctx).filter { it.active }.forEach { pause(ctx, it) }
    }

    @Synchronized fun remove(ctx: Context, target: Plan) {
        pause(ctx, target)
        prefs(ctx).edit { remove(target.id) }
        ctx.getSystemService(NotificationManager::class.java).cancel(target.id.hashCode())
    }

    @Synchronized fun finish(ctx: Context, plan: Plan, ok: Boolean, info: String): Boolean {
        if (list(ctx).none { it == plan && it.active }) return false
        val time = SimpleDateFormat("MM/dd HH:mm", Locale.KOREA).format(Date())
        val message = "$time  " + (if (ok) "완료" else "실패") + " · " + info
        val next = plan.copy(count = plan.count + 1, lastSuccess = ok, history = (listOf(message) + plan.history).take(5))
        store(ctx, next)
        runCatching { announce(ctx, next, info) }
        if (next.done && plan.trigger == Trigger.INTERVAL) WorkManager.getInstance(ctx).cancelAllWorkByTag(token(plan))
        return true
    }

    @SuppressLint("MissingPermission")
    private fun announce(ctx: Context, p: Plan, info: String) {
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = ctx.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel(TAG, "자동화 결과", NotificationManager.IMPORTANCE_DEFAULT))
        val id = p.id.hashCode()
        val intent = Intent().setClassName(ctx, ctx.packageName + ".MainActivity")
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("dev.mobileworkbench.OPEN_AUTOMATION", true)
            .putExtra("dev.mobileworkbench.AUTOMATION_PROJECT", p.project)
        val click = PendingIntent.getActivity(ctx, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val note = Notification.Builder(ctx, TAG)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(if (p.lastSuccess) "Mobile Workbench 자동화 완료" else "Mobile Workbench 자동화 실패")
            .setContentText(info).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(click).setAutoCancel(true).build()
        manager.notify(id, note)
    }
}

class CheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        Plans.lock.withLock {
            val ctx = applicationContext
            val current = Plans.list(ctx).firstOrNull {
                it.id == inputData.getString("id") && it.generation == inputData.getInt("version", -1) && it.active
            } ?: return@withLock Result.success()
            val result = try {
                val dir = selectedProject(ctx.filesDir, current.project) ?: error("Project missing")
                val files = Workspaces(ctx)
                if (current.skill.isNotEmpty()) {
                    require(current.skill in files.skillNames(dir))
                    true to "검토한 스킬이 준비됐어요. 앱에서 실행을 확인하세요."
                } else {
                    val n = files.changes(dir).size
                    true to "기준점 이후 바뀐 파일 " + n + "개"
                }
            } catch (c: CancellationException) { throw c }
              catch (_: Exception) { false to "프로젝트와 검토한 스킬을 확인하세요." }
            currentCoroutineContext().ensureActive()
            Plans.finish(ctx, current, result.first, result.second)
            if (result.first || current.trigger == Trigger.INTERVAL) Result.success() else Result.failure()
        }
    }
}
