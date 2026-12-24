package app.cineark.tv.feature.player

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlin.coroutines.CoroutineContext

/** 在调用线程提交任务时记录 Job，避免快速完成的协程先从 parent.children 消失。 */
internal class RecordingTestScope : CoroutineScope {
    private val submissions = ThreadLocal<MutableSet<Job>>()

    override val coroutineContext: CoroutineContext = SupervisorJob() + object : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            submissions.get()?.let { jobs ->
                // 切换季时取消旧请求也会触发调度，只记录新启动的任务。
                val job = checkNotNull(context[Job])
                if (job.isActive) jobs.add(job)
            }
            Dispatchers.IO.dispatch(context, block)
        }
    }

    fun captureLaunch(action: () -> Unit): Job {
        check(submissions.get() == null)
        val jobs = mutableSetOf<Job>()
        submissions.set(jobs)
        return try {
            action()
            jobs.single()
        } finally {
            submissions.remove()
        }
    }
}
