# WorkManager reloads workers by their class name from its persisted job list.
-keep class dev.mobileworkbench.extra.** extends androidx.work.ListenableWorker { *; }
-keep class dev.mobileworkbench.extra.PhoneService { *; }
