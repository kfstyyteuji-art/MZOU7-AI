package com.teuji.mzou7agent;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * v7 core: pure-Java AI engine pieces with zero Android imports, so the
 * whole file is unit-testable on a desktop JVM and safe on minSdk 26.
 *
 * Contents:
 *  - {@link EngineState}: engine states with Arabic labels.
 *  - {@link ToolRegistry}: tool registration, JSON input validation
 *    (unknown tool / missing or mistyped fields rejected in Arabic),
 *    approval flags, and a compact tool list text for the model.
 *  - {@link TaskEngine} + {@link Task}/{@link Phase}: durable multi-phase
 *    tasks, cooperative pause/resume/cancel between phases, per-phase
 *    attempt limits with an optional fallback tool, a real timestamped
 *    execution log, and JSON save/load so a task survives app restart
 *    and continues from the first incomplete phase.
 *  - {@link ProjectMemoryStore}: per-project context in JSON; fields
 *    marked sensitive (or with sensitive-looking keys) are refused
 *    unless the call passes an explicit approval flag.
 *  - {@link Verifier}: self-verification records with evidence and a
 *    final verdict that never declares success when a mandatory check
 *    failed (or when nothing mandatory was checked at all).
 *
 * Threading: {@link TaskEngine#run} is synchronous on the caller's
 * thread (the coordinator runs it in the background). Pause/cancel are
 * cooperative: {@link Task#pause()} / {@link Task#cancel()} may be
 * called from any thread and take effect between phases/attempts.
 *
 * JSON: parsing reuses the existing package-private {@link Json};
 * serialization is a small internal writer below (Json has no writer).
 */
public class CoreEngine {

    // ------------------------------------------------------------------
    // Engine states
    // ------------------------------------------------------------------

    public enum EngineState {
        IDLE("خامل"),
        THINKING("يفكّر"),
        SEARCHING("يبحث"),
        PLANNING("يخطّط"),
        EXECUTING("ينفّذ"),
        CODING("يبرمج"),
        DESIGNING("يصمّم"),
        TESTING("يختبر"),
        WAITING_APPROVAL("بانتظار الموافقة"),
        PAUSED("موقوف مؤقتاً"),
        DONE("تمّ"),
        FAILED("فشل");

        public final String labelAr;

        EngineState(String labelAr) {
            this.labelAr = labelAr;
        }

        public static EngineState fromName(String name, EngineState fallback) {
            if (name != null) {
                for (EngineState s : values()) {
                    if (s.name().equals(name)) return s;
                }
            }
            return fallback;
        }
    }

    public interface StateListener {
        void onStateChanged(EngineState oldState, EngineState newState);
    }

    // ------------------------------------------------------------------
    // Facade: one registry + one task engine + current state
    // ------------------------------------------------------------------

    private final ToolRegistry registry = new ToolRegistry();
    private final TaskEngine taskEngine = new TaskEngine();
    private volatile EngineState state = EngineState.IDLE;
    private StateListener stateListener;

    public ToolRegistry registry() {
        return registry;
    }

    public TaskEngine taskEngine() {
        return taskEngine;
    }

    public EngineState state() {
        return state;
    }

    public void setStateListener(StateListener listener) {
        this.stateListener = listener;
    }

    public void setState(EngineState newState) {
        if (newState == null || newState == state) return;
        EngineState old = state;
        state = newState;
        StateListener l = stateListener;
        if (l != null) l.onStateChanged(old, newState);
    }

    /** Compact tool list text to hand to the model. */
    public String describeToolsForModel() {
        return registry.describeForModel();
    }

    /**
     * Runs a task on the calling thread, mirroring task-engine states
     * into this engine's state. Gate may be null (approval-required
     * tools then pause the task in WAITING_APPROVAL).
     */
    public TaskStatus runTask(Task task, ApprovalGate gate,
                              TaskListener listener) {
        setState(EngineState.EXECUTING);
        TaskListener bridge = new TaskListener() {
            @Override
            public void onEngineState(EngineState s, Task t, Phase p) {
                setState(s);
                if (listener != null) listener.onEngineState(s, t, p);
            }

            @Override
            public void onLog(Task t, String line) {
                if (listener != null) listener.onLog(t, line);
            }
        };
        return taskEngine.run(task, registry, gate, bridge);
    }

    // ------------------------------------------------------------------
    // Tool registry
    // ------------------------------------------------------------------

    public enum FieldType {
        STRING("نص"),
        NUMBER("رقم"),
        BOOLEAN("صح/خطأ"),
        OBJECT("كائن"),
        ARRAY("قائمة"),
        ANY("أي نوع");

        public final String labelAr;

        FieldType(String labelAr) {
            this.labelAr = labelAr;
        }

        boolean matches(Object v) {
            switch (this) {
                case STRING: return v instanceof String;
                case NUMBER: return v instanceof Number;
                case BOOLEAN: return v instanceof Boolean;
                case OBJECT: return v instanceof Map;
                case ARRAY: return v instanceof List;
                default: return true;
            }
        }
    }

    /** One declared input field of a tool. */
    public static class Field {
        public final String name;
        public final FieldType type;
        public final boolean required;

        public Field(String name, FieldType type, boolean required) {
            this.name = name == null ? "" : name.trim();
            this.type = type == null ? FieldType.ANY : type;
            this.required = required;
        }

        public static Field req(String name, FieldType type) {
            return new Field(name, type, true);
        }

        public static Field opt(String name, FieldType type) {
            return new Field(name, type, false);
        }
    }

    /** Result returned by a tool executor. */
    public static class ToolResult {
        public final boolean ok;
        public final String output;
        public final String error;

        private ToolResult(boolean ok, String output, String error) {
            this.ok = ok;
            this.output = output == null ? "" : output;
            this.error = error == null ? "" : error;
        }

        public static ToolResult ok(String output) {
            return new ToolResult(true, output, "");
        }

        public static ToolResult fail(String errorAr) {
            return new ToolResult(false, "", errorAr);
        }
    }

    public interface ToolExecutor {
        ToolResult execute(Map<String, Object> input) throws Exception;
    }

    public static class Tool {
        public final String id;
        public final String nameAr;
        public final String description;
        public final List<Field> fields;
        public final boolean requiresApproval;
        public final ToolExecutor executor;

        public Tool(String id, String nameAr, String description,
                    List<Field> fields, boolean requiresApproval,
                    ToolExecutor executor) {
            this.id = id == null ? "" : id.trim();
            this.nameAr = nameAr == null ? "" : nameAr;
            this.description = description == null ? "" : description;
            this.fields = fields == null
                    ? new ArrayList<Field>() : new ArrayList<Field>(fields);
            this.requiresApproval = requiresApproval;
            this.executor = executor;
        }
    }

    /** Outcome of validating tool inputs before execution. */
    public static class ValidationResult {
        public final boolean ok;
        public final String errorAr;
        /** Parsed inputs when ok (empty map otherwise). */
        public final Map<String, Object> input;

        private ValidationResult(boolean ok, String errorAr,
                                 Map<String, Object> input) {
            this.ok = ok;
            this.errorAr = errorAr == null ? "" : errorAr;
            this.input = input == null
                    ? new LinkedHashMap<String, Object>() : input;
        }

        static ValidationResult ok(Map<String, Object> input) {
            return new ValidationResult(true, "", input);
        }

        static ValidationResult fail(String errorAr) {
            return new ValidationResult(false, errorAr, null);
        }
    }

    public static class ToolRegistry {
        private final Map<String, Tool> tools =
                new LinkedHashMap<String, Tool>();

        /**
         * Registers a tool. Returns false (registering nothing) when the
         * id is empty, the executor is null, or the id already exists —
         * a duplicate registration never silently replaces a tool.
         */
        public synchronized boolean register(Tool tool) {
            if (tool == null || tool.id.isEmpty() || tool.executor == null) {
                return false;
            }
            if (tools.containsKey(tool.id)) return false;
            tools.put(tool.id, tool);
            return true;
        }

        public synchronized Tool get(String id) {
            return id == null ? null : tools.get(id.trim());
        }

        public synchronized boolean has(String id) {
            return get(id) != null;
        }

        public synchronized int size() {
            return tools.size();
        }

        public synchronized List<Tool> list() {
            return new ArrayList<Tool>(tools.values());
        }

        /** Validates raw JSON text as the inputs of a tool. */
        public ValidationResult validate(String toolId, String inputJson) {
            Tool tool = get(toolId);
            if (tool == null) {
                return ValidationResult.fail(
                        "أداة غير موجودة: «" + safe(toolId) + "»");
            }
            String text = inputJson == null ? "" : inputJson.trim();
            if (text.isEmpty()) text = "{}";
            Object parsed;
            try {
                parsed = Json.parse(text);
            } catch (RuntimeException e) {
                return ValidationResult.fail(
                        "مدخلات JSON غير صالحة للأداة «" + tool.id + "»: "
                                + e.getMessage());
            }
            if (!(parsed instanceof Map)) {
                return ValidationResult.fail(
                        "مدخلات الأداة «" + tool.id
                                + "» يجب أن تكون كائن JSON {..}");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) parsed;
            return validateMap(tool, map);
        }

        /** Validates an already-parsed input map. */
        public ValidationResult validate(String toolId,
                                         Map<String, Object> input) {
            Tool tool = get(toolId);
            if (tool == null) {
                return ValidationResult.fail(
                        "أداة غير موجودة: «" + safe(toolId) + "»");
            }
            return validateMap(tool, input);
        }

        private ValidationResult validateMap(Tool tool,
                                             Map<String, Object> input) {
            Map<String, Object> in = input == null
                    ? new LinkedHashMap<String, Object>() : input;
            for (Field f : tool.fields) {
                Object v = in.get(f.name);
                boolean missing = v == null
                        || (v instanceof String
                            && ((String) v).trim().isEmpty());
                if (missing) {
                    if (f.required) {
                        return ValidationResult.fail(
                                "مدخلات ناقصة للأداة «" + tool.id
                                        + "»: الحقل «" + f.name
                                        + "» مطلوب (" + f.type.labelAr + ")");
                    }
                    continue;
                }
                if (!f.type.matches(v)) {
                    return ValidationResult.fail(
                            "نوع خاطئ في مدخلات الأداة «" + tool.id
                                    + "»: الحقل «" + f.name + "» متوقع "
                                    + f.type.labelAr);
                }
            }
            // Extra undeclared fields are allowed (forward compatible).
            return ValidationResult.ok(
                    new LinkedHashMap<String, Object>(in));
        }

        /**
         * Validates then executes a tool from raw JSON. Approval-required
         * tools refuse to run unless {@code approved} is true.
         */
        public ToolResult execute(String toolId, String inputJson,
                                  boolean approved) {
            ValidationResult v = validate(toolId, inputJson);
            if (!v.ok) return ToolResult.fail(v.errorAr);
            return executeValidated(get(toolId), v.input, approved);
        }

        /** Validates then executes a tool from a parsed input map. */
        public ToolResult execute(String toolId, Map<String, Object> input,
                                  boolean approved) {
            ValidationResult v = validate(toolId, input);
            if (!v.ok) return ToolResult.fail(v.errorAr);
            return executeValidated(get(toolId), v.input, approved);
        }

        private ToolResult executeValidated(Tool tool,
                                            Map<String, Object> input,
                                            boolean approved) {
            if (tool.requiresApproval && !approved) {
                return ToolResult.fail(
                        "الأداة «" + tool.id + "» (" + tool.nameAr
                                + ") تحتاج موافقة صريحة قبل التنفيذ");
            }
            try {
                ToolResult r = tool.executor.execute(input);
                if (r == null) {
                    return ToolResult.fail(
                            "الأداة «" + tool.id + "» لم تُرجع نتيجة");
                }
                return r;
            } catch (Exception e) {
                String msg = e.getMessage();
                return ToolResult.fail(
                        "فشلت الأداة «" + tool.id + "»: "
                                + (msg == null || msg.isEmpty()
                                   ? e.getClass().getSimpleName() : msg));
            }
        }

        /**
         * Compact one-line-per-tool list for the model prompt:
         * {@code - id | الاسم | الوصف | inputs: name*:string, x?:number
         * | approval:yes}  (* = required, ? = optional).
         */
        public synchronized String describeForModel() {
            if (tools.isEmpty()) return "(لا أدوات مسجلة)";
            StringBuilder sb = new StringBuilder();
            for (Tool t : tools.values()) {
                if (sb.length() > 0) sb.append('\n');
                sb.append("- ").append(t.id)
                        .append(" | ").append(t.nameAr)
                        .append(" | ").append(t.description)
                        .append(" | inputs: ");
                if (t.fields.isEmpty()) {
                    sb.append("none");
                } else {
                    for (int i = 0; i < t.fields.size(); i++) {
                        Field f = t.fields.get(i);
                        if (i > 0) sb.append(", ");
                        sb.append(f.name)
                                .append(f.required ? "*" : "?")
                                .append(':')
                                .append(f.type.name().toLowerCase(Locale.US));
                    }
                }
                sb.append(" | approval:")
                        .append(t.requiresApproval ? "yes" : "no");
            }
            return sb.toString();
        }
    }

    // ------------------------------------------------------------------
    // Durable autonomous tasks
    // ------------------------------------------------------------------

    public enum TaskStatus {
        RUNNING("قيد التنفيذ"),
        PAUSED("موقوفة مؤقتاً"),
        CANCELLED("ملغاة"),
        COMPLETED("مكتملة"),
        FAILED("فاشلة");

        public final String labelAr;

        TaskStatus(String labelAr) {
            this.labelAr = labelAr;
        }

        public static TaskStatus fromName(String name, TaskStatus fallback) {
            if (name != null) {
                for (TaskStatus s : values()) {
                    if (s.name().equals(name)) return s;
                }
            }
            return fallback;
        }
    }

    public enum PhaseStatus {
        PENDING("بانتظار التنفيذ"),
        RUNNING("قيد التنفيذ"),
        DONE("منجزة"),
        FAILED("فاشلة"),
        SKIPPED("متخطاة");

        public final String labelAr;

        PhaseStatus(String labelAr) {
            this.labelAr = labelAr;
        }

        public static PhaseStatus fromName(String name,
                                           PhaseStatus fallback) {
            if (name != null) {
                for (PhaseStatus s : values()) {
                    if (s.name().equals(name)) return s;
                }
            }
            return fallback;
        }
    }

    /** One step of a task: run one tool (with optional fallback). */
    public static class Phase {
        public String description;
        public String toolId;
        public Map<String, Object> input =
                new LinkedHashMap<String, Object>();
        /** Set when the raw input JSON could not be parsed. */
        public String inputParseError = "";
        public String inputRaw = "";
        /** Optional fallback tool id, tried after attempts run out. */
        public String fallbackToolId = "";
        public Map<String, Object> fallbackInput;
        public int maxAttempts = 1;
        public int attempts = 0;
        public PhaseStatus status = PhaseStatus.PENDING;
        public String result = "";
        public String error = "";
        public boolean usedFallback = false;
        public boolean approved = false;
        public boolean fallbackApproved = false;
        /** Engine state shown while this phase runs. */
        public EngineState stateHint = EngineState.EXECUTING;
        public long startedAt = 0;
        public long finishedAt = 0;

        public Phase(String description, String toolId,
                     Map<String, Object> input) {
            this.description = description == null ? "" : description;
            this.toolId = toolId == null ? "" : toolId.trim();
            if (input != null) {
                this.input = new LinkedHashMap<String, Object>(input);
            }
        }

        /** Input as raw JSON text; a parse error fails the phase honestly. */
        public Phase(String description, String toolId, String inputJson) {
            this.description = description == null ? "" : description;
            this.toolId = toolId == null ? "" : toolId.trim();
            String text = inputJson == null ? "" : inputJson.trim();
            if (text.isEmpty()) return;
            try {
                Object parsed = Json.parse(text);
                if (parsed instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> map = (Map<String, Object>) parsed;
                    this.input = new LinkedHashMap<String, Object>(map);
                } else {
                    this.inputRaw = text;
                    this.inputParseError =
                            "مدخلات المرحلة يجب أن تكون كائن JSON {..}";
                }
            } catch (RuntimeException e) {
                this.inputRaw = text;
                this.inputParseError =
                        "مدخلات JSON غير صالحة: " + e.getMessage();
            }
        }

        public Phase withMaxAttempts(int n) {
            this.maxAttempts = Math.max(1, Math.min(20, n));
            return this;
        }

        public Phase withFallback(String fallbackToolId,
                                  Map<String, Object> fallbackInput) {
            this.fallbackToolId =
                    fallbackToolId == null ? "" : fallbackToolId.trim();
            this.fallbackInput = fallbackInput == null ? null
                    : new LinkedHashMap<String, Object>(fallbackInput);
            return this;
        }

        public Phase withStateHint(EngineState hint) {
            if (hint != null) this.stateHint = hint;
            return this;
        }

        public boolean isComplete() {
            return status == PhaseStatus.DONE
                    || status == PhaseStatus.SKIPPED;
        }
    }

    public static class Task {
        public final String id;
        public String originalRequest;
        public long createdAt;
        public long updatedAt;
        public volatile TaskStatus status = TaskStatus.RUNNING;
        public final List<Phase> phases = new ArrayList<Phase>();
        /** Real execution log, one timestamped line per entry. */
        public final List<String> log = new ArrayList<String>();

        volatile boolean pauseRequested = false;
        volatile boolean cancelRequested = false;

        public Task(String originalRequest) {
            this(UUID.randomUUID().toString(), originalRequest);
        }

        Task(String id, String originalRequest) {
            this.id = id == null || id.isEmpty()
                    ? UUID.randomUUID().toString() : id;
            this.originalRequest =
                    originalRequest == null ? "" : originalRequest;
            this.createdAt = System.currentTimeMillis();
            this.updatedAt = this.createdAt;
        }

        public Task addPhase(Phase phase) {
            if (phase != null) phases.add(phase);
            return this;
        }

        /** Cooperative pause: takes effect between phases/attempts. */
        public void pause() {
            pauseRequested = true;
        }

        /** Cooperative cancel: takes effect between phases/attempts. */
        public void cancel() {
            cancelRequested = true;
        }

        public boolean isPauseRequested() {
            return pauseRequested;
        }

        public boolean isCancelRequested() {
            return cancelRequested;
        }

        /** Index of the first phase not DONE/SKIPPED, or -1 when all done. */
        public int firstIncompleteIndex() {
            for (int i = 0; i < phases.size(); i++) {
                if (!phases.get(i).isComplete()) return i;
            }
            return -1;
        }

        public int doneCount() {
            int n = 0;
            for (Phase p : phases) if (p.isComplete()) n++;
            return n;
        }

        public String progressAr() {
            return doneCount() + "/" + phases.size() + " مراحل — "
                    + status.labelAr;
        }

        synchronized void addLog(String message) {
            log.add(timestamp() + " " + message);
            updatedAt = System.currentTimeMillis();
        }
    }

    /** Asks the user (via the coordinator UI) to approve a tool call. */
    public interface ApprovalGate {
        boolean approve(Tool tool, Map<String, Object> input,
                        Task task, Phase phase);
    }

    public interface TaskListener {
        void onEngineState(EngineState state, Task task, Phase phase);

        void onLog(Task task, String line);
    }

    public static class TaskEngine {

        public Task createTask(String originalRequest, List<Phase> phases) {
            Task task = new Task(originalRequest);
            if (phases != null) {
                for (Phase p : phases) task.addPhase(p);
            }
            task.addLog("أُنشئت المهمة: " + task.originalRequest
                    + " (" + task.phases.size() + " مراحل)");
            return task;
        }

        public TaskStatus run(Task task, ToolRegistry registry) {
            return run(task, registry, null, null);
        }

        /** Clears a pending pause and continues from the incomplete phase. */
        public TaskStatus resume(Task task, ToolRegistry registry,
                                 ApprovalGate gate, TaskListener listener) {
            if (task != null) task.pauseRequested = false;
            return run(task, registry, gate, listener);
        }

        /** Requests a cooperative pause (see {@link Task#pause()}). */
        public void pause(Task task) {
            if (task != null) task.pause();
        }

        /** Requests a cooperative cancel (see {@link Task#cancel()}). */
        public void cancel(Task task) {
            if (task != null) task.cancel();
        }

        /**
         * Runs phases from the first incomplete one until the task
         * completes, fails, is paused/cancelled cooperatively, or an
         * approval-required tool is not approved (task then PAUSED with
         * engine state WAITING_APPROVAL; call run/resume again with a
         * gate that approves). Re-running a FAILED task retries its
         * failed phase with a fresh attempt budget.
         */
        public TaskStatus run(Task task, ToolRegistry registry,
                              ApprovalGate gate, TaskListener listener) {
            if (task == null) return TaskStatus.FAILED;
            if (task.status == TaskStatus.COMPLETED) return task.status;
            if (task.status == TaskStatus.CANCELLED
                    || task.cancelRequested) {
                return finishCancelled(task, listener);
            }
            task.status = TaskStatus.RUNNING;
            emit(listener, EngineState.EXECUTING, task, null);
            log(task, listener, "بدأ/استُؤنف التنفيذ من المرحلة "
                    + (task.firstIncompleteIndex() + 1) + "/"
                    + task.phases.size());

            while (true) {
                int idx = task.firstIncompleteIndex();
                if (idx < 0) {
                    task.status = TaskStatus.COMPLETED;
                    log(task, listener, "اكتملت المهمة بنجاح");
                    emit(listener, EngineState.DONE, task, null);
                    return task.status;
                }
                if (task.cancelRequested) {
                    return finishCancelled(task, listener);
                }
                if (task.pauseRequested) {
                    task.status = TaskStatus.PAUSED;
                    log(task, listener,
                            "أُوقفت المهمة مؤقتاً قبل المرحلة " + (idx + 1));
                    emit(listener, EngineState.PAUSED, task,
                            task.phases.get(idx));
                    return task.status;
                }

                Phase phase = task.phases.get(idx);
                if (phase.status == PhaseStatus.FAILED) {
                    // Explicit re-run: fresh attempt budget for this phase.
                    phase.attempts = 0;
                    phase.error = "";
                    phase.status = PhaseStatus.PENDING;
                    log(task, listener, "إعادة محاولة المرحلة الفاشلة "
                            + (idx + 1) + ": " + phase.description);
                }

                TaskStatus stop = runPhase(task, idx, phase, registry,
                        gate, listener);
                if (stop != null) return stop;
                // Phase DONE: loop re-checks pause/cancel before the next.
            }
        }

        private TaskStatus finishCancelled(Task task,
                                           TaskListener listener) {
            task.status = TaskStatus.CANCELLED;
            log(task, listener, "أُلغيت المهمة");
            emit(listener, EngineState.PAUSED, task, null);
            return task.status;
        }

        /** Returns null when the phase completed, else the stop status. */
        private TaskStatus runPhase(Task task, int idx, Phase phase,
                                    ToolRegistry registry,
                                    ApprovalGate gate,
                                    TaskListener listener) {
            phase.status = PhaseStatus.RUNNING;
            phase.startedAt = System.currentTimeMillis();
            emit(listener, phase.stateHint, task, phase);
            log(task, listener, "المرحلة " + (idx + 1) + "/"
                    + task.phases.size() + ": " + phase.description
                    + " [أداة: " + phase.toolId + "]");

            if (!phase.inputParseError.isEmpty()) {
                return failPhase(task, idx, phase, phase.inputParseError,
                        listener);
            }

            ToolResult result = tryTool(task, idx, phase, phase.toolId,
                    phase.input, false, registry, gate, listener);
            if (result == null) return task.status; // paused/cancelled/waiting
            if (result.ok) {
                return completePhase(task, idx, phase, result.output,
                        false, listener);
            }

            String primaryError = result.error;
            if (!phase.fallbackToolId.isEmpty()
                    && !phase.fallbackToolId.equals(phase.toolId)) {
                log(task, listener, "فشلت الأداة الأساسية، تجربة البديل «"
                        + phase.fallbackToolId + "»");
                Map<String, Object> fbInput = phase.fallbackInput != null
                        ? phase.fallbackInput : phase.input;
                ToolResult fb = tryTool(task, idx, phase,
                        phase.fallbackToolId, fbInput, true, registry,
                        gate, listener);
                if (fb == null) return task.status;
                if (fb.ok) {
                    return completePhase(task, idx, phase, fb.output,
                            true, listener);
                }
                return failPhase(task, idx, phase,
                        primaryError + " | البديل: " + fb.error, listener);
            }
            return failPhase(task, idx, phase, primaryError, listener);
        }

        /**
         * Attempts one tool up to the phase attempt limit. Returns the
         * last result, or null when execution must stop (pause, cancel,
         * or approval not granted) with task.status already set.
         */
        private ToolResult tryTool(Task task, int idx, Phase phase,
                                   String toolId,
                                   Map<String, Object> input,
                                   boolean isFallback,
                                   ToolRegistry registry,
                                   ApprovalGate gate,
                                   TaskListener listener) {
            Tool tool = registry == null ? null : registry.get(toolId);
            if (tool == null) {
                phase.attempts++;
                return ToolResult.fail("أداة غير موجودة: «" + toolId + "»");
            }
            if (tool.requiresApproval
                    && !(isFallback ? phase.fallbackApproved
                                    : phase.approved)) {
                emit(listener, EngineState.WAITING_APPROVAL, task, phase);
                boolean granted = gate != null
                        && gate.approve(tool, input, task, phase);
                if (!granted) {
                    task.status = TaskStatus.PAUSED;
                    phase.status = PhaseStatus.PENDING;
                    log(task, listener, "بانتظار موافقة على الأداة «"
                            + toolId + "» — أُوقفت المهمة مؤقتاً");
                    return null;
                }
                if (isFallback) phase.fallbackApproved = true;
                else phase.approved = true;
                emit(listener, phase.stateHint, task, phase);
            }

            int limit = Math.max(1, phase.maxAttempts);
            ToolResult last = ToolResult.fail("لم تُنفَّذ الأداة");
            for (int attempt = 1; attempt <= limit; attempt++) {
                if (task.cancelRequested) {
                    phase.status = PhaseStatus.PENDING;
                    finishCancelled(task, listener);
                    return null;
                }
                if (task.pauseRequested) {
                    phase.status = PhaseStatus.PENDING;
                    task.status = TaskStatus.PAUSED;
                    log(task, listener, "أُوقفت المهمة مؤقتاً أثناء المرحلة "
                            + (idx + 1));
                    emit(listener, EngineState.PAUSED, task, phase);
                    return null;
                }
                phase.attempts++;
                last = registry.execute(toolId, input, true);
                if (last.ok) return last;
                log(task, listener, "محاولة " + attempt + "/" + limit
                        + " للأداة «" + toolId + "» فشلت: " + last.error);
            }
            return last;
        }

        private TaskStatus completePhase(Task task, int idx, Phase phase,
                                         String output, boolean viaFallback,
                                         TaskListener listener) {
            phase.status = PhaseStatus.DONE;
            phase.result = output == null ? "" : output;
            phase.error = "";
            phase.usedFallback = viaFallback;
            phase.finishedAt = System.currentTimeMillis();
            log(task, listener, "أُنجزت المرحلة " + (idx + 1)
                    + (viaFallback ? " (عبر البديل)" : "")
                    + (phase.result.isEmpty() ? ""
                       : ": " + truncate(phase.result, 200)));
            return null;
        }

        private TaskStatus failPhase(Task task, int idx, Phase phase,
                                     String error,
                                     TaskListener listener) {
            phase.status = PhaseStatus.FAILED;
            phase.error = error == null ? "" : error;
            phase.finishedAt = System.currentTimeMillis();
            task.status = TaskStatus.FAILED;
            log(task, listener, "فشلت المرحلة " + (idx + 1) + ": "
                    + phase.error);
            emit(listener, EngineState.FAILED, task, phase);
            return task.status;
        }

        private void emit(TaskListener listener, EngineState state,
                          Task task, Phase phase) {
            if (listener != null) listener.onEngineState(state, task, phase);
        }

        private void log(Task task, TaskListener listener, String msg) {
            task.addLog(msg);
            if (listener != null) {
                listener.onLog(task, task.log.get(task.log.size() - 1));
            }
        }

        // ---------------- persistence ----------------

        /** Saves all tasks as JSON (atomic via temp file + rename). */
        public void saveTasks(List<Task> tasks, File file)
                throws IOException {
            List<Object> arr = new ArrayList<Object>();
            if (tasks != null) {
                for (Task t : tasks) arr.add(taskToMap(t));
            }
            Map<String, Object> root = new LinkedHashMap<String, Object>();
            root.put("version", 1);
            root.put("tasks", arr);
            writeFileAtomic(file, writeJson(root));
        }

        /**
         * Loads tasks saved by {@link #saveTasks}. A missing file yields
         * an empty list. Recovery honesty: a phase left RUNNING (app
         * died mid-phase) resets to PENDING, and a task left RUNNING
         * comes back PAUSED so nothing resumes without an explicit run.
         */
        public List<Task> loadTasks(File file) throws IOException {
            List<Task> out = new ArrayList<Task>();
            if (file == null || !file.isFile()) return out;
            String text = readFile(file);
            if (text.trim().isEmpty()) return out;
            Object parsed;
            try {
                parsed = Json.parse(text);
            } catch (RuntimeException e) {
                throw new IOException("ملف المهام تالف: " + e.getMessage());
            }
            if (!(parsed instanceof Map)) {
                throw new IOException("ملف المهام تالف: الجذر ليس كائناً");
            }
            Object arr = ((Map<?, ?>) parsed).get("tasks");
            if (arr instanceof List) {
                for (Object o : (List<?>) arr) {
                    if (o instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> m = (Map<String, Object>) o;
                        out.add(taskFromMap(m));
                    }
                }
            }
            return out;
        }

        private Map<String, Object> taskToMap(Task t) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("id", t.id);
            m.put("request", t.originalRequest);
            m.put("status", t.status.name());
            m.put("createdAt", t.createdAt);
            m.put("updatedAt", t.updatedAt);
            List<Object> phases = new ArrayList<Object>();
            for (Phase p : t.phases) phases.add(phaseToMap(p));
            m.put("phases", phases);
            List<Object> log = new ArrayList<Object>();
            synchronized (t) {
                log.addAll(t.log);
            }
            m.put("log", log);
            return m;
        }

        private Map<String, Object> phaseToMap(Phase p) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("description", p.description);
            m.put("toolId", p.toolId);
            m.put("input", p.input);
            if (!p.inputParseError.isEmpty()) {
                m.put("inputRaw", p.inputRaw);
                m.put("inputParseError", p.inputParseError);
            }
            m.put("fallbackToolId", p.fallbackToolId);
            if (p.fallbackInput != null) {
                m.put("fallbackInput", p.fallbackInput);
            }
            m.put("maxAttempts", p.maxAttempts);
            m.put("attempts", p.attempts);
            m.put("status", p.status.name());
            m.put("result", p.result);
            m.put("error", p.error);
            m.put("usedFallback", p.usedFallback);
            m.put("approved", p.approved);
            m.put("fallbackApproved", p.fallbackApproved);
            m.put("stateHint", p.stateHint.name());
            m.put("startedAt", p.startedAt);
            m.put("finishedAt", p.finishedAt);
            return m;
        }

        private Task taskFromMap(Map<String, Object> m) {
            Task t = new Task(Json.str(m, "id"), Json.str(m, "request"));
            t.createdAt = (long) Json.num(m, "createdAt", t.createdAt);
            t.updatedAt = (long) Json.num(m, "updatedAt", t.updatedAt);
            t.status = TaskStatus.fromName(Json.str(m, "status"),
                    TaskStatus.PAUSED);
            Object phases = m.get("phases");
            if (phases instanceof List) {
                for (Object o : (List<?>) phases) {
                    if (o instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> pm = (Map<String, Object>) o;
                        t.phases.add(phaseFromMap(pm));
                    }
                }
            }
            Object log = m.get("log");
            if (log instanceof List) {
                for (Object o : (List<?>) log) {
                    if (o instanceof String) t.log.add((String) o);
                }
            }
            // Recovery: interrupted work never pretends to still run.
            boolean interrupted = false;
            for (Phase p : t.phases) {
                if (p.status == PhaseStatus.RUNNING) {
                    p.status = PhaseStatus.PENDING;
                    interrupted = true;
                }
            }
            if (t.status == TaskStatus.RUNNING) {
                t.status = TaskStatus.PAUSED;
                interrupted = true;
            }
            if (interrupted) {
                t.addLog("استُعيدت المهمة بعد إعادة الفتح — "
                        + "تُستأنف من المرحلة "
                        + (t.firstIncompleteIndex() + 1));
            }
            return t;
        }

        private Phase phaseFromMap(Map<String, Object> m) {
            Phase p = new Phase(Json.str(m, "description"),
                    Json.str(m, "toolId"), asMap(m.get("input")));
            p.inputRaw = Json.str(m, "inputRaw");
            p.inputParseError = Json.str(m, "inputParseError");
            p.fallbackToolId = Json.str(m, "fallbackToolId");
            if (m.get("fallbackInput") instanceof Map) {
                p.fallbackInput = asMap(m.get("fallbackInput"));
            }
            p.maxAttempts = Math.max(1,
                    (int) Json.num(m, "maxAttempts", 1));
            p.attempts = (int) Json.num(m, "attempts", 0);
            p.status = PhaseStatus.fromName(Json.str(m, "status"),
                    PhaseStatus.PENDING);
            p.result = Json.str(m, "result");
            p.error = Json.str(m, "error");
            p.usedFallback = Json.bool(m, "usedFallback");
            p.approved = Json.bool(m, "approved");
            p.fallbackApproved = Json.bool(m, "fallbackApproved");
            p.stateHint = EngineState.fromName(Json.str(m, "stateHint"),
                    EngineState.EXECUTING);
            p.startedAt = (long) Json.num(m, "startedAt", 0);
            p.finishedAt = (long) Json.num(m, "finishedAt", 0);
            return p;
        }
    }

    /**
     * File-backed task collection: load once, upsert as tasks progress,
     * so the coordinator can persist after every phase/log line.
     */
    public static class TaskStore {
        private final File file;
        private final TaskEngine engine = new TaskEngine();
        private final List<Task> tasks = new ArrayList<Task>();

        public TaskStore(File file) throws IOException {
            this.file = file;
            tasks.addAll(engine.loadTasks(file));
        }

        public synchronized List<Task> list() {
            return new ArrayList<Task>(tasks);
        }

        public synchronized Task get(String id) {
            for (Task t : tasks) if (t.id.equals(id)) return t;
            return null;
        }

        public synchronized void upsert(Task task) throws IOException {
            if (task == null) return;
            for (int i = 0; i < tasks.size(); i++) {
                if (tasks.get(i).id.equals(task.id)) {
                    tasks.set(i, task);
                    persist();
                    return;
                }
            }
            tasks.add(task);
            persist();
        }

        public synchronized boolean remove(String id) throws IOException {
            for (int i = 0; i < tasks.size(); i++) {
                if (tasks.get(i).id.equals(id)) {
                    tasks.remove(i);
                    persist();
                    return true;
                }
            }
            return false;
        }

        public synchronized void persist() throws IOException {
            engine.saveTasks(tasks, file);
        }
    }

    // ------------------------------------------------------------------
    // Project memory
    // ------------------------------------------------------------------

    /** Outcome of a project-memory save/update. */
    public static class SaveResult {
        public final boolean ok;
        public final String errorAr;

        private SaveResult(boolean ok, String errorAr) {
            this.ok = ok;
            this.errorAr = errorAr == null ? "" : errorAr;
        }

        static SaveResult ok() {
            return new SaveResult(true, "");
        }

        static SaveResult fail(String errorAr) {
            return new SaveResult(false, errorAr);
        }
    }

    public static class ErrorFix {
        public String error;
        public String solution;

        public ErrorFix(String error, String solution) {
            this.error = error == null ? "" : error;
            this.solution = solution == null ? "" : solution;
        }
    }

    /** Saved context of one project. */
    public static class ProjectContext {
        public String name;
        public String summary = "";
        public final List<String> files = new ArrayList<String>();
        public final List<String> toolsUsed = new ArrayList<String>();
        public final List<ErrorFix> errors = new ArrayList<ErrorFix>();
        /** Where work stopped / what to do next. */
        public String lastPoint = "";
        public long updatedAt = System.currentTimeMillis();
        /** Free-form extra fields (non-sensitive). */
        public final Map<String, String> extraFields =
                new LinkedHashMap<String, String>();
        /**
         * Fields explicitly marked sensitive. The store refuses to save
         * a project carrying these unless the save call passes an
         * explicit approval flag. Extra fields whose key merely looks
         * sensitive (password/token/secret/مفتاح…) are treated the same.
         */
        public final Map<String, String> sensitiveFields =
                new LinkedHashMap<String, String>();

        public ProjectContext(String name) {
            this.name = name == null ? "" : name.trim();
        }

        public ProjectContext markSensitive(String key, String value) {
            if (key != null && !key.trim().isEmpty()) {
                sensitiveFields.put(key.trim(),
                        value == null ? "" : value);
            }
            return this;
        }

        public ProjectContext addErrorFix(String error, String solution) {
            errors.add(new ErrorFix(error, solution));
            return this;
        }

        /** Keys that would block a save without explicit approval. */
        public Set<String> sensitiveKeys() {
            Set<String> keys = new LinkedHashSet<String>(
                    sensitiveFields.keySet());
            for (String k : extraFields.keySet()) {
                if (looksSensitiveKey(k)) keys.add(k);
            }
            return keys;
        }
    }

    static boolean looksSensitiveKey(String key) {
        if (key == null) return false;
        String k = key.toLowerCase(Locale.US);
        return k.contains("password") || k.contains("passwd")
                || k.contains("secret") || k.contains("token")
                || k.contains("apikey") || k.contains("api_key")
                || k.contains("api-key") || k.contains("private")
                || k.contains("credential")
                || key.contains("كلمة سر") || key.contains("كلمة السر")
                || key.contains("مفتاح") || key.contains("سرّي")
                || key.contains("سري");
    }

    /**
     * JSON file store of project contexts. Sensitive fields are only
     * written when {@code allowSensitive} is explicitly true in the
     * save call; otherwise the whole save is refused and nothing is
     * written (no partial/leaky persistence).
     */
    public static class ProjectMemoryStore {
        private final File file;
        private final List<ProjectContext> projects =
                new ArrayList<ProjectContext>();

        public ProjectMemoryStore(File file) throws IOException {
            this.file = file;
            load();
        }

        public synchronized void load() throws IOException {
            projects.clear();
            if (file == null || !file.isFile()) return;
            String text = readFile(file);
            if (text.trim().isEmpty()) return;
            Object parsed;
            try {
                parsed = Json.parse(text);
            } catch (RuntimeException e) {
                throw new IOException(
                        "ملف ذاكرة المشاريع تالف: " + e.getMessage());
            }
            if (!(parsed instanceof Map)) {
                throw new IOException("ملف ذاكرة المشاريع تالف: الجذر ليس كائناً");
            }
            Object arr = ((Map<?, ?>) parsed).get("projects");
            if (arr instanceof List) {
                for (Object o : (List<?>) arr) {
                    if (o instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> m = (Map<String, Object>) o;
                        projects.add(projectFromMap(m));
                    }
                }
            }
        }

        public synchronized List<ProjectContext> list() {
            return new ArrayList<ProjectContext>(projects);
        }

        public synchronized ProjectContext get(String name) {
            if (name == null) return null;
            for (ProjectContext p : projects) {
                if (p.name.equals(name.trim())) return p;
            }
            return null;
        }

        /**
         * Upserts a project by name. Refuses (writing nothing) when the
         * project carries sensitive fields and {@code allowSensitive}
         * is false.
         */
        public synchronized SaveResult save(ProjectContext project,
                                            boolean allowSensitive)
                throws IOException {
            if (project == null || project.name.isEmpty()) {
                return SaveResult.fail("اسم المشروع مطلوب لحفظ ذاكرته");
            }
            Set<String> sensitive = project.sensitiveKeys();
            if (!sensitive.isEmpty() && !allowSensitive) {
                return SaveResult.fail(
                        "رُفض حفظ ذاكرة المشروع «" + project.name
                                + "»: حقول حساسة " + sensitive
                                + " دون موافقة صريحة على حفظها");
            }
            project.updatedAt = System.currentTimeMillis();
            ProjectContext existing = get(project.name);
            if (existing != null) projects.remove(existing);
            projects.add(project);
            persist();
            return SaveResult.ok();
        }

        public synchronized SaveResult updateSummary(String name,
                                                     String summary)
                throws IOException {
            ProjectContext p = get(name);
            if (p == null) {
                return SaveResult.fail(
                        "مشروع غير موجود في الذاكرة: «" + safe(name) + "»");
            }
            p.summary = summary == null ? "" : summary;
            p.updatedAt = System.currentTimeMillis();
            persist();
            return SaveResult.ok();
        }

        public synchronized boolean delete(String name) throws IOException {
            ProjectContext p = get(name);
            if (p == null) return false;
            projects.remove(p);
            persist();
            return true;
        }

        private void persist() throws IOException {
            List<Object> arr = new ArrayList<Object>();
            for (ProjectContext p : projects) arr.add(projectToMap(p));
            Map<String, Object> root = new LinkedHashMap<String, Object>();
            root.put("version", 1);
            root.put("projects", arr);
            writeFileAtomic(file, writeJson(root));
        }

        private Map<String, Object> projectToMap(ProjectContext p) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("name", p.name);
            m.put("summary", p.summary);
            m.put("files", new ArrayList<Object>(p.files));
            m.put("toolsUsed", new ArrayList<Object>(p.toolsUsed));
            List<Object> errs = new ArrayList<Object>();
            for (ErrorFix e : p.errors) {
                Map<String, Object> em =
                        new LinkedHashMap<String, Object>();
                em.put("error", e.error);
                em.put("solution", e.solution);
                errs.add(em);
            }
            m.put("errors", errs);
            m.put("lastPoint", p.lastPoint);
            m.put("updatedAt", p.updatedAt);
            m.put("extra", new LinkedHashMap<String, Object>(p.extraFields));
            m.put("sensitive",
                    new LinkedHashMap<String, Object>(p.sensitiveFields));
            return m;
        }

        private ProjectContext projectFromMap(Map<String, Object> m) {
            ProjectContext p = new ProjectContext(Json.str(m, "name"));
            p.summary = Json.str(m, "summary");
            addStrings(p.files, m.get("files"));
            addStrings(p.toolsUsed, m.get("toolsUsed"));
            Object errs = m.get("errors");
            if (errs instanceof List) {
                for (Object o : (List<?>) errs) {
                    if (o instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> em = (Map<String, Object>) o;
                        p.errors.add(new ErrorFix(Json.str(em, "error"),
                                Json.str(em, "solution")));
                    }
                }
            }
            p.lastPoint = Json.str(m, "lastPoint");
            p.updatedAt = (long) Json.num(m, "updatedAt", p.updatedAt);
            addStringMap(p.extraFields, m.get("extra"));
            addStringMap(p.sensitiveFields, m.get("sensitive"));
            return p;
        }

        private void addStrings(List<String> into, Object value) {
            if (value instanceof List) {
                for (Object o : (List<?>) value) {
                    if (o instanceof String) into.add((String) o);
                }
            }
        }

        private void addStringMap(Map<String, String> into, Object value) {
            if (value instanceof Map) {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) {
                    if (e.getKey() instanceof String
                            && e.getValue() instanceof String) {
                        into.put((String) e.getKey(), (String) e.getValue());
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Self-verification
    // ------------------------------------------------------------------

    public static class Verifier {

        /** One verification record: what was checked, result, evidence. */
        public static class Check {
            public final String what;
            public final boolean passed;
            public final boolean mandatory;
            /** Evidence, e.g. file size, duration, package name, hash. */
            public final String evidence;
            public final long at;

            public Check(String what, boolean passed, boolean mandatory,
                         String evidence) {
                this.what = what == null ? "" : what;
                this.passed = passed;
                this.mandatory = mandatory;
                this.evidence = evidence == null ? "" : evidence;
                this.at = System.currentTimeMillis();
            }
        }

        public static class Report {
            public final List<Check> checks = new ArrayList<Check>();

            public Report add(Check check) {
                if (check != null) checks.add(check);
                return this;
            }

            public Report add(String what, boolean passed,
                              boolean mandatory, String evidence) {
                return add(new Check(what, passed, mandatory, evidence));
            }

            /**
             * Final verdict: success only when at least one mandatory
             * check ran and every mandatory check passed. Optional
             * failures are reported but do not flip the verdict; an
             * empty/unchecked report is never a success.
             */
            public boolean isSuccess() {
                boolean anyMandatory = false;
                for (Check c : checks) {
                    if (!c.mandatory) continue;
                    anyMandatory = true;
                    if (!c.passed) return false;
                }
                return anyMandatory;
            }

            public String summaryAr() {
                StringBuilder sb = new StringBuilder();
                sb.append(isSuccess() ? "التحقق: نجاح" : "التحقق: لم ينجح");
                for (Check c : checks) {
                    sb.append('\n')
                            .append(c.passed ? "[ناجح] " : "[فاشل] ")
                            .append(c.mandatory ? "(إلزامي) " : "(اختياري) ")
                            .append(c.what);
                    if (!c.evidence.isEmpty()) {
                        sb.append(" — الدليل: ").append(c.evidence);
                    }
                }
                if (checks.isEmpty()) {
                    sb.append("\nلا فحوصات مسجلة");
                }
                return sb.toString();
            }
        }

        /** Generic boolean check with evidence. */
        public static Check checkTrue(Report report, String what,
                                      boolean condition, boolean mandatory,
                                      String evidence) {
            Check c = new Check(what, condition, mandatory, evidence);
            if (report != null) report.add(c);
            return c;
        }

        /** File exists and is non-empty; evidence carries path + size. */
        public static Check checkFileNonEmpty(Report report, String what,
                                              File file, boolean mandatory) {
            boolean ok = file != null && file.isFile() && file.length() > 0;
            String evidence = file == null ? "لا ملف"
                    : "المسار=" + file.getPath()
                      + " الحجم=" + (file.isFile() ? file.length() : 0)
                      + " بايت";
            Check c = new Check(what, ok, mandatory, evidence);
            if (report != null) report.add(c);
            return c;
        }

        /** SHA-256 of a file as lowercase hex. */
        public static String sha256Hex(File file) throws IOException {
            MessageDigest md = newSha256();
            InputStream in = new FileInputStream(file);
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            } finally {
                in.close();
            }
            return toHex(md.digest());
        }

        /** SHA-256 of UTF-8 text as lowercase hex. */
        public static String sha256Hex(String text) {
            MessageDigest md = newSha256();
            byte[] bytes;
            try {
                bytes = (text == null ? "" : text).getBytes("UTF-8");
            } catch (java.io.UnsupportedEncodingException e) {
                bytes = new byte[0]; // UTF-8 always exists
            }
            return toHex(md.digest(bytes));
        }

        /** File SHA-256 equals the expected hex (case-insensitive). */
        public static Check checkFileSha256(Report report, String what,
                                            File file, String expectedHex,
                                            boolean mandatory) {
            boolean ok = false;
            String evidence;
            try {
                String actual = sha256Hex(file);
                ok = expectedHex != null
                        && actual.equalsIgnoreCase(expectedHex.trim());
                evidence = "sha256=" + actual
                        + " المتوقع=" + safe(expectedHex);
            } catch (Exception e) {
                evidence = "تعذر حساب البصمة: " + e.getMessage();
            }
            Check c = new Check(what, ok, mandatory, evidence);
            if (report != null) report.add(c);
            return c;
        }

        private static MessageDigest newSha256() {
            try {
                return MessageDigest.getInstance("SHA-256");
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IllegalStateException("SHA-256 غير متاح", e);
            }
        }

        private static String toHex(byte[] bytes) {
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        }
    }

    // ------------------------------------------------------------------
    // Internal JSON writer + file helpers (Json.java stays untouched)
    // ------------------------------------------------------------------

    /** Serializes Map/List/String/Number/Boolean/null to JSON text. */
    static String writeJson(Object value) {
        StringBuilder sb = new StringBuilder();
        writeJsonInto(sb, value);
        return sb.toString();
    }

    private static void writeJsonInto(StringBuilder sb, Object value) {
        if (value == null) {
            sb.append("null");
        } else if (value instanceof String) {
            sb.append(Json.quote((String) value));
        } else if (value instanceof Boolean) {
            sb.append(((Boolean) value).booleanValue() ? "true" : "false");
        } else if (value instanceof Number) {
            Number n = (Number) value;
            double d = n.doubleValue();
            if (d == Math.floor(d) && !Double.isInfinite(d)
                    && Math.abs(d) < 1e15) {
                sb.append(Long.toString((long) d));
            } else {
                sb.append(Double.toString(d));
            }
        } else if (value instanceof Map) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append(Json.quote(String.valueOf(e.getKey())))
                        .append(':');
                writeJsonInto(sb, e.getValue());
            }
            sb.append('}');
        } else if (value instanceof Iterable) {
            sb.append('[');
            boolean first = true;
            for (Object o : (Iterable<?>) value) {
                if (!first) sb.append(',');
                first = false;
                writeJsonInto(sb, o);
            }
            sb.append(']');
        } else {
            sb.append(Json.quote(String.valueOf(value)));
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> asMap(Object value) {
        if (value instanceof Map) {
            return new LinkedHashMap<String, Object>(
                    (Map<String, Object>) value);
        }
        return new LinkedHashMap<String, Object>();
    }

    static String readFile(File file) throws IOException {
        InputStream in = new FileInputStream(file);
        try {
            java.io.ByteArrayOutputStream out =
                    new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            in.close();
        }
    }

    /** Writes via a sibling temp file + rename; falls back to direct. */
    static void writeFileAtomic(File file, String text) throws IOException {
        if (file == null) throw new IOException("لا مسار ملف للحفظ");
        File parent = file.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.isDirectory()) {
            parent.mkdirs();
        }
        File tmp = new File(parent, file.getName() + ".tmp");
        writeFile(tmp, text);
        if (!tmp.renameTo(file)) {
            writeFile(file, text);
            tmp.delete();
        }
    }

    private static void writeFile(File file, String text)
            throws IOException {
        OutputStream out = new FileOutputStream(file);
        try {
            out.write(text.getBytes("UTF-8"));
            out.flush();
        } finally {
            out.close();
        }
    }

    static String timestamp() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date());
    }

    static String safe(String s) {
        return s == null ? "" : s;
    }

    static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    // Kept for callers that prefer an unmodifiable view of checks etc.
    static <T> List<T> unmodifiable(List<T> list) {
        return Collections.unmodifiableList(list);
    }
}
