package com.teuji.mzou7agent;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Desktop-JVM tests for the v7 core engine: tool registry validation,
 * durable task lifecycle (run/pause/resume/cancel/fallback/approval),
 * JSON persistence and recovery, project memory with sensitive-field
 * refusal, and self-verification verdicts.
 *
 * Run:  javac -encoding UTF-8 -d /tmp/v7core \
 *         src/com/teuji/mzou7agent/Json.java \
 *         src/com/teuji/mzou7agent/CoreEngine.java \
 *         test/V7CoreTest.java
 *       java -cp /tmp/v7core com.teuji.mzou7agent.V7CoreTest
 */
public class V7CoreTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    private static Map<String, Object> input(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    private static CoreEngine.Tool echoTool() {
        return new CoreEngine.Tool("echo", "صدى", "يعيد النص كما هو",
                Arrays.asList(
                        CoreEngine.Field.req("text",
                                CoreEngine.FieldType.STRING),
                        CoreEngine.Field.opt("count",
                                CoreEngine.FieldType.NUMBER)),
                false,
                new CoreEngine.ToolExecutor() {
                    @Override
                    public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        return CoreEngine.ToolResult.ok(
                                "echo:" + in.get("text"));
                    }
                });
    }

    public static void main(String[] args) throws Exception {
        File tmpDir = Files.createTempDirectory("v7core").toFile();

        // --- Engine states ---
        check("12 engine states", CoreEngine.EngineState.values().length == 12);
        boolean labelsOk = true;
        for (CoreEngine.EngineState s : CoreEngine.EngineState.values()) {
            if (s.labelAr.isEmpty()) labelsOk = false;
        }
        check("every state has Arabic label", labelsOk);
        check("WAITING_APPROVAL label",
                "بانتظار الموافقة".equals(
                        CoreEngine.EngineState.WAITING_APPROVAL.labelAr));

        // --- Tool registry ---
        CoreEngine engine = new CoreEngine();
        CoreEngine.ToolRegistry reg = engine.registry();
        check("register echo", reg.register(echoTool()));
        check("duplicate register refused", !reg.register(echoTool()));
        check("register null refused", !reg.register(null));

        CoreEngine.ValidationResult unknown =
                reg.validate("nope", "{\"text\":\"x\"}");
        check("unknown tool rejected", !unknown.ok
                && unknown.errorAr.contains("غير موجودة"));
        CoreEngine.ValidationResult missing = reg.validate("echo", "{}");
        check("missing required rejected", !missing.ok
                && missing.errorAr.contains("text"));
        CoreEngine.ValidationResult emptyReq =
                reg.validate("echo", "{\"text\":\"  \"}");
        check("blank required rejected", !emptyReq.ok);
        CoreEngine.ValidationResult wrongType =
                reg.validate("echo", "{\"text\":\"x\",\"count\":\"كثير\"}");
        check("wrong type rejected", !wrongType.ok
                && wrongType.errorAr.contains("count"));
        CoreEngine.ValidationResult badJson =
                reg.validate("echo", "{text:");
        check("bad JSON rejected", !badJson.ok);
        CoreEngine.ValidationResult notObject =
                reg.validate("echo", "[1,2]");
        check("non-object JSON rejected", !notObject.ok);
        check("valid input accepted",
                reg.validate("echo", "{\"text\":\"مرحبا\",\"count\":2}").ok);
        check("execute unknown fails in Arabic",
                !reg.execute("ghost", "{}", true).ok);
        CoreEngine.ToolResult echoOut =
                reg.execute("echo", "{\"text\":\"مرحبا\"}", false);
        check("execute echo works", echoOut.ok
                && "echo:مرحبا".equals(echoOut.output));

        // Approval-required tool at registry level.
        reg.register(new CoreEngine.Tool("danger", "خطير", "يحتاج موافقة",
                new ArrayList<CoreEngine.Field>(), true,
                new CoreEngine.ToolExecutor() {
                    @Override
                    public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        return CoreEngine.ToolResult.ok("done");
                    }
                }));
        check("approval tool refused without approval",
                !reg.execute("danger", "{}", false).ok);
        check("approval tool runs with approval",
                reg.execute("danger", "{}", true).ok);

        String modelList = reg.describeForModel();
        check("model list mentions tools+fields+approval",
                modelList.contains("echo") && modelList.contains("text*")
                        && modelList.contains("count?")
                        && modelList.contains("approval:yes"));

        // --- Full task lifecycle ---
        CoreEngine.TaskEngine tasks = engine.taskEngine();
        List<CoreEngine.Phase> phases = Arrays.asList(
                new CoreEngine.Phase("خطوة أولى", "echo",
                        input("text", "واحد")),
                new CoreEngine.Phase("خطوة ثانية", "echo",
                        "{\"text\":\"اثنان\"}")
                        .withStateHint(CoreEngine.EngineState.CODING));
        CoreEngine.Task task = tasks.createTask("طلب تجريبي كامل", phases);
        CoreEngine.TaskStatus st = engine.runTask(task, null, null);
        check("task completes", st == CoreEngine.TaskStatus.COMPLETED);
        check("both phases done", task.doneCount() == 2
                && task.firstIncompleteIndex() == -1);
        check("phase results recorded",
                "echo:واحد".equals(task.phases.get(0).result)
                        && "echo:اثنان".equals(task.phases.get(1).result));
        check("execution log has timestamped lines", task.log.size() >= 4
                && task.log.get(0).matches("^\\d{4}-\\d{2}-\\d{2} .*"));
        check("engine state DONE after run",
                engine.state() == CoreEngine.EngineState.DONE);

        // --- Retry within attempt limit, then success ---
        final int[] flakyCalls = {0};
        reg.register(new CoreEngine.Tool("flaky", "متقلب", "يفشل أول مرة",
                new ArrayList<CoreEngine.Field>(), false,
                new CoreEngine.ToolExecutor() {
                    @Override
                    public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        flakyCalls[0]++;
                        return flakyCalls[0] < 2
                                ? CoreEngine.ToolResult.fail("عطل مؤقت")
                                : CoreEngine.ToolResult.ok("اشتغل");
                    }
                }));
        CoreEngine.Task flakyTask = tasks.createTask("مهمة متقلبة",
                Arrays.asList(new CoreEngine.Phase("محاولة", "flaky",
                        input()).withMaxAttempts(3)));
        check("retry then success completes task",
                tasks.run(flakyTask, reg)
                        == CoreEngine.TaskStatus.COMPLETED
                        && flakyTask.phases.get(0).attempts == 2);

        // --- Phase failure then fallback tool ---
        reg.register(new CoreEngine.Tool("always_fail", "يفشل دائماً", "",
                new ArrayList<CoreEngine.Field>(), false,
                new CoreEngine.ToolExecutor() {
                    @Override
                    public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        return CoreEngine.ToolResult.fail("مستحيل");
                    }
                }));
        CoreEngine.Task fbTask = tasks.createTask("مهمة ببديل",
                Arrays.asList(new CoreEngine.Phase("خطوة", "always_fail",
                        input()).withMaxAttempts(2)
                        .withFallback("echo", input("text", "بديل"))));
        check("fallback rescues phase",
                tasks.run(fbTask, reg) == CoreEngine.TaskStatus.COMPLETED
                        && fbTask.phases.get(0).usedFallback
                        && "echo:بديل".equals(fbTask.phases.get(0).result));

        // --- Failure without fallback, then explicit re-run retries ---
        final boolean[] fixed = {false};
        reg.register(new CoreEngine.Tool("fixable", "قابل للإصلاح", "",
                new ArrayList<CoreEngine.Field>(), false,
                new CoreEngine.ToolExecutor() {
                    @Override
                    public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        return fixed[0]
                                ? CoreEngine.ToolResult.ok("تم الإصلاح")
                                : CoreEngine.ToolResult.fail("معطّل");
                    }
                }));
        CoreEngine.Task failTask = tasks.createTask("مهمة فاشلة",
                Arrays.asList(
                        new CoreEngine.Phase("معطّلة", "fixable", input()),
                        new CoreEngine.Phase("لاحقة", "echo",
                                input("text", "بعد"))));
        check("task fails without fallback",
                tasks.run(failTask, reg) == CoreEngine.TaskStatus.FAILED
                        && failTask.phases.get(1).status
                           == CoreEngine.PhaseStatus.PENDING);
        fixed[0] = true;
        check("re-run retries failed phase and completes",
                tasks.run(failTask, reg) == CoreEngine.TaskStatus.COMPLETED
                        && failTask.doneCount() == 2);

        // --- Cooperative pause between phases, then resume ---
        final CoreEngine.Task[] pauseRef = new CoreEngine.Task[1];
        reg.register(new CoreEngine.Tool("pauser", "يوقف", "",
                new ArrayList<CoreEngine.Field>(), false,
                new CoreEngine.ToolExecutor() {
                    @Override
                    public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        pauseRef[0].pause();
                        return CoreEngine.ToolResult.ok("أوقفنا");
                    }
                }));
        CoreEngine.Task pauseTask = tasks.createTask("مهمة توقف",
                Arrays.asList(
                        new CoreEngine.Phase("توقف هنا", "pauser", input()),
                        new CoreEngine.Phase("بعد التوقف", "echo",
                                input("text", "كمل"))));
        pauseRef[0] = pauseTask;
        check("pause stops before next phase",
                tasks.run(pauseTask, reg) == CoreEngine.TaskStatus.PAUSED
                        && pauseTask.phases.get(0).isComplete()
                        && !pauseTask.phases.get(1).isComplete());
        check("resume completes from incomplete phase",
                tasks.resume(pauseTask, reg, null, null)
                        == CoreEngine.TaskStatus.COMPLETED
                        && pauseTask.doneCount() == 2);

        // --- Cooperative cancel ---
        final CoreEngine.Task[] cancelRef = new CoreEngine.Task[1];
        reg.register(new CoreEngine.Tool("canceller", "يلغي", "",
                new ArrayList<CoreEngine.Field>(), false,
                new CoreEngine.ToolExecutor() {
                    @Override
                    public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        cancelRef[0].cancel();
                        return CoreEngine.ToolResult.ok("ألغينا");
                    }
                }));
        CoreEngine.Task cancelTask = tasks.createTask("مهمة إلغاء",
                Arrays.asList(
                        new CoreEngine.Phase("إلغاء هنا", "canceller",
                                input()),
                        new CoreEngine.Phase("لن تعمل", "echo",
                                input("text", "لا"))));
        cancelRef[0] = cancelTask;
        check("cancel stops task, later phase untouched",
                tasks.run(cancelTask, reg)
                        == CoreEngine.TaskStatus.CANCELLED
                        && cancelTask.phases.get(1).status
                           == CoreEngine.PhaseStatus.PENDING
                        && cancelTask.phases.get(1).attempts == 0);

        // --- Approval gate: denial pauses, approval resumes ---
        CoreEngine.Task approvalTask = tasks.createTask("مهمة موافقة",
                Arrays.asList(new CoreEngine.Phase("خطوة خطيرة", "danger",
                        input())));
        CoreEngine.ApprovalGate deny = new CoreEngine.ApprovalGate() {
            @Override
            public boolean approve(CoreEngine.Tool tool,
                                   Map<String, Object> in,
                                   CoreEngine.Task t, CoreEngine.Phase p) {
                return false;
            }
        };
        check("denied approval pauses task",
                tasks.run(approvalTask, reg, deny, null)
                        == CoreEngine.TaskStatus.PAUSED
                        && approvalTask.phases.get(0).attempts == 0);
        CoreEngine.ApprovalGate grant = new CoreEngine.ApprovalGate() {
            @Override
            public boolean approve(CoreEngine.Tool tool,
                                   Map<String, Object> in,
                                   CoreEngine.Task t, CoreEngine.Phase p) {
                return true;
            }
        };
        check("granted approval completes task",
                tasks.resume(approvalTask, reg, grant, null)
                        == CoreEngine.TaskStatus.COMPLETED);

        // --- Task persistence + recovery after restart ---
        File tasksFile = new File(tmpDir, "tasks.json");
        CoreEngine.Task durable = tasks.createTask("مهمة دائمة \"باقتباس\"\nوسطر",
                Arrays.asList(
                        new CoreEngine.Phase("منجزة", "echo",
                                input("text", "أ")),
                        new CoreEngine.Phase("متبقية", "echo",
                                input("text", "ب"))));
        // Simulate app dying mid-second-phase.
        durable.phases.get(0).status = CoreEngine.PhaseStatus.DONE;
        durable.phases.get(0).result = "echo:أ";
        durable.phases.get(1).status = CoreEngine.PhaseStatus.RUNNING;
        durable.status = CoreEngine.TaskStatus.RUNNING;
        tasks.saveTasks(Arrays.asList(durable, task), tasksFile);
        check("tasks file written non-empty",
                tasksFile.isFile() && tasksFile.length() > 0);

        List<CoreEngine.Task> loaded = tasks.loadTasks(tasksFile);
        check("two tasks loaded", loaded.size() == 2);
        CoreEngine.Task restored = loaded.get(0);
        check("request round-trips with quotes/newline",
                durable.originalRequest.equals(restored.originalRequest));
        check("interrupted task restored PAUSED, phase PENDING",
                restored.status == CoreEngine.TaskStatus.PAUSED
                        && restored.phases.get(1).status
                           == CoreEngine.PhaseStatus.PENDING
                        && restored.phases.get(0).isComplete());
        check("restored task continues from incomplete phase",
                tasks.resume(restored, reg, null, null)
                        == CoreEngine.TaskStatus.COMPLETED
                        && "echo:ب".equals(restored.phases.get(1).result));
        check("missing tasks file loads empty",
                tasks.loadTasks(new File(tmpDir, "nope.json")).isEmpty());

        // TaskStore upsert/remove.
        File storeFile = new File(tmpDir, "store.json");
        CoreEngine.TaskStore store = new CoreEngine.TaskStore(storeFile);
        store.upsert(restored);
        CoreEngine.TaskStore store2 = new CoreEngine.TaskStore(storeFile);
        check("task store persists across instances",
                store2.get(restored.id) != null
                        && store2.list().size() == 1);
        check("task store remove works",
                store2.remove(restored.id) && store2.list().isEmpty());

        // --- Project memory ---
        File memFile = new File(tmpDir, "projects.json");
        CoreEngine.ProjectMemoryStore mem =
                new CoreEngine.ProjectMemoryStore(memFile);
        CoreEngine.ProjectContext proj =
                new CoreEngine.ProjectContext("مشروعي");
        proj.summary = "تطبيق مصروفات";
        proj.files.add("Main.java");
        proj.toolsUsed.add("echo");
        proj.addErrorFix("تعطل البناء", "أصلحنا الاستيراد");
        proj.lastPoint = "وصلنا لشاشة الإعدادات";
        proj.extraFields.put("لغة", "عربي");
        check("save project ok", mem.save(proj, false).ok);

        CoreEngine.ProjectMemoryStore mem2 =
                new CoreEngine.ProjectMemoryStore(memFile);
        CoreEngine.ProjectContext back = mem2.get("مشروعي");
        check("project round-trips", back != null
                && "تطبيق مصروفات".equals(back.summary)
                && back.files.contains("Main.java")
                && back.toolsUsed.contains("echo")
                && back.errors.size() == 1
                && "أصلحنا الاستيراد".equals(back.errors.get(0).solution)
                && "وصلنا لشاشة الإعدادات".equals(back.lastPoint)
                && "عربي".equals(back.extraFields.get("لغة")));
        check("list projects", mem2.list().size() == 1);
        check("update summary", mem2.updateSummary("مشروعي",
                "ملخص جديد").ok
                && "ملخص جديد".equals(
                        new CoreEngine.ProjectMemoryStore(memFile)
                                .get("مشروعي").summary));
        check("update missing project refused",
                !mem2.updateSummary("وهمي", "x").ok);

        // Sensitive refusal: marked field without approval flag.
        CoreEngine.ProjectContext secret =
                new CoreEngine.ProjectContext("سري");
        secret.summary = "فيه مفتاح";
        secret.markSensitive("apiKey", "sk-test-123");
        CoreEngine.SaveResult refused = mem2.save(secret, false);
        check("sensitive save refused without approval", !refused.ok
                && refused.errorAr.contains("حساسة"));
        check("refused project not persisted",
                new CoreEngine.ProjectMemoryStore(memFile).get("سري")
                        == null);
        // Sensitive-looking extra key is treated as sensitive too.
        CoreEngine.ProjectContext sneaky =
                new CoreEngine.ProjectContext("متسلل");
        sneaky.extraFields.put("password", "1234");
        check("sensitive-looking extra key refused",
                !mem2.save(sneaky, false).ok);
        check("sensitive save allowed with explicit approval",
                mem2.save(secret, true).ok
                        && "sk-test-123".equals(
                                new CoreEngine.ProjectMemoryStore(memFile)
                                        .get("سري").sensitiveFields
                                        .get("apiKey")));
        check("delete project", mem2.delete("سري")
                && mem2.get("سري") == null && !mem2.delete("سري"));

        // --- Self-verification ---
        File artifact = new File(tmpDir, "artifact.bin");
        FileOutputStream fos = new FileOutputStream(artifact);
        fos.write("abc".getBytes("UTF-8"));
        fos.close();
        check("sha256 of 'abc' matches known vector",
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
                        .equals(CoreEngine.Verifier.sha256Hex(artifact)));
        check("sha256 of text matches file",
                CoreEngine.Verifier.sha256Hex("abc")
                        .equals(CoreEngine.Verifier.sha256Hex(artifact)));

        CoreEngine.Verifier.Report report = new CoreEngine.Verifier.Report();
        check("empty report is not success", !report.isSuccess());
        CoreEngine.Verifier.checkFileNonEmpty(report, "الملف موجود",
                artifact, true);
        CoreEngine.Verifier.checkFileSha256(report, "البصمة صحيحة",
                artifact,
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                true);
        CoreEngine.Verifier.checkTrue(report, "فحص اختياري فاشل", false,
                false, "دليل اختياري");
        check("mandatory pass + optional fail = success",
                report.isSuccess());
        check("summary carries evidence",
                report.summaryAr().contains("الحجم=3")
                        && report.summaryAr().contains("sha256="));

        CoreEngine.Verifier.Report bad = new CoreEngine.Verifier.Report();
        CoreEngine.Verifier.checkFileNonEmpty(bad, "ملف مفقود",
                new File(tmpDir, "missing.bin"), true);
        CoreEngine.Verifier.checkTrue(bad, "فحص ناجح", true, true, "");
        check("mandatory failure blocks success verdict", !bad.isSuccess());

        CoreEngine.Verifier.Report wrongHash =
                new CoreEngine.Verifier.Report();
        CoreEngine.Verifier.checkFileSha256(wrongHash, "بصمة خاطئة",
                artifact, "0000", true);
        check("wrong hash fails mandatory check", !wrongHash.isSuccess());

        System.out.println("\nV7CoreTest: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
