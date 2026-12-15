package com.wuwa.vision.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wuwa.vision.capture.CaptureRegion;
import com.wuwa.vision.capture.ScreenCapture;
import com.wuwa.vision.config.RegionConfigService;
import com.wuwa.vision.config.WuwaVisionProperties;
import com.wuwa.vision.engine.enums.ActionType;
import com.wuwa.vision.engine.enums.ReadyType;
import com.wuwa.vision.engine.enums.TriggerType;
import com.wuwa.vision.engine.model.*;
import com.wuwa.vision.overlay.OverlayWindow;
import com.wuwa.vision.recognition.ImageMatcher;
import com.wuwa.vision.recognition.model.MatchResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 轴执行引擎。
 *
 * <p>核心循环：
 * <ol>
 *   <li>每 150ms tick 一次</li>
 *   <li>取当前角色 → 当前动作 → 评估触发条件</li>
 *   <li>触发满足 → 推进动作；角色内动作全部完成 → 推进角色</li>
 *   <li>所有角色完成 → onComplete()</li>
 * </ol>
 *
 */
@Slf4j
@RequiredArgsConstructor
public class RotationEngine {

    /**
     * 游戏悬浮提示窗
     */
    private final OverlayWindow overlay;

    /**
     * 屏幕截取接口
     */
    private final ScreenCapture capture;

    /**
     * tick 间隔下限（毫秒）。
     *
     * <p>单拍耗时（截屏 + 模板匹配，实测 50~600ms）一旦超过间隔本身，调度器就是贴着跑，
     * 再调小也不会更快，只会白烧 CPU，因此低于此值一律夹紧。
     */
    private static final long MIN_TICK_INTERVAL_MS = 20;

    /**
     * tick 间隔上限（毫秒）。超过半秒识别滞后肉眼可感，作为误配置的兜底。
     */
    private static final long MAX_TICK_INTERVAL_MS = 1000;

    /**
     * 平A/重击节点未配置 trigger 时的默认推进延时
     */
    private static final long DEFAULT_TIMED_ACTION_MS = 1000;

    /**
     * 扫描路径
     */
    private static final String TEMPLATE_DIR = "templates/";

    /**
     * 图像识别组件
     */
    private final ImageMatcher matcher;

    /**
     * 匹配配置（多尺度范围组按 actionType / 策略选用）
     */
    private final WuwaVisionProperties props;

    /**
     * 编队检查组件
     */
    private final FormationCheckService formationCheckService;

    /**
     * 截取区域手动覆盖解析（config/capture-regions.json，有覆盖用覆盖否则按比例自动计算）
     */
    private final RegionConfigService regionSettings;

    /**
     * jackson组件，todo 改为注入的方式
     */
    private final ObjectMapper jsonMapper = new ObjectMapper();

    /**
     * 保存当前这个任务的引用，便于后续方法操作
     */
    private ScheduledFuture<?> scheduledFuture;

    /**
     * 顺序执行线程池，单线程
     */
    private final ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "rotation-engine");
                t.setDaemon(true);
                return t;
            });
    /**
     * 当前运行的轴信息
     */
    private Rotation rotation;

    /**
     * 当前角色索引（-1 表示未开始），开始后设置为0
     */
    private final AtomicInteger currentCharacterIndex = new AtomicInteger(-1);
    /**
     * 当前角色内的动作索引。
     * <ul>
     *   <li>{@code -2} — 未开始</li>
     *   <li>{@code -1} — 等待入场确认（FormationCheckService 检测出战角色）</li>
     *   <li>{@code >= 0} — 执行该索引的动作</li>
     * </ul>
     */
    private final AtomicInteger currentActionIndex = new AtomicInteger(-2);

    private final AtomicBoolean running = new AtomicBoolean(false);

    private final AtomicBoolean paused = new AtomicBoolean(false);

    /**
     * 启动倒计时进行中（与 running 互斥：倒数结束才 doStart 置 running）
     */
    private final AtomicBoolean countdownActive = new AtomicBoolean(false);

    /**
     * 倒计时调度任务，stop/pause 时取消
     */
    private volatile ScheduledFuture<?> countdownFuture;

    /**
     * 倒计时截止时间戳（epoch ms），用于计算剩余显示
     */
    private volatile long countdownEndAt;

    private volatile long lastTriggerTime;

    private volatile CaptureRegion captureRegion = CaptureRegion.SKILL_BAR;

    /**
     * 当前动作是否已检测到 ready。
     * <p>用于两阶段检测：
     * <ul>
     *   <li>false — 只检测 ready，不检测 trigger</li>
     *   <li>true — ready 已就绪，开始检测 trigger</li>
     * </ul>
     */
    private final AtomicBoolean actionReady = new AtomicBoolean(false);

    /**
     * GONE 消抖：连续确认「图标已消失」的次数，以及上一次计入的采样时刻。
     * <p>图标带渲染动画（出现光效、包裹光效）时，单帧置信度可能掉到阈值以下，
     * 单帧就推进会把「还没按」误判成「已按」。要求连续若干次、且两次采样间隔
     * 不小于 {@code engine.gone-confirm-gap-ms} 才通过。
     * <p>只在引擎线程读写，节点切换时在 {@link #tryMarkReady} 里清零。
     */
    private int goneConfirmCount;

    private long goneConfirmLastTime;

    public void loadFromClasspath(String resourcePath) throws IOException {
        InputStream is = getClass().getClassLoader().getResourceAsStream(resourcePath);
        if (is == null) throw new IOException("轴文件不存在: " + resourcePath);
        this.rotation = jsonMapper.readValue(is, Rotation.class);
        log.info("加载轴: {}", rotation);
    }

    public void load(Rotation r) {
        // 换轴时取消进行中的倒计时，避免旧轴倒数完启动新轴
        if (countdownActive.getAndSet(false)) {
            cancelCountdownTask();
        }
        this.rotation = r;
        currentCharacterIndex.set(-1);
        currentActionIndex.set(-1);
        actionReady.set(false);
        overlay.setActionReady(false);
        log.info("引擎加载轴: {}", r.getName());
        overlay.toast("已加载: " + r.getName(), "success");
    }

    public Rotation getCurrentRotation() {
        return rotation;
    }

    public boolean isRunning() {
        return running.get();
    }

    /**
     * 启动倒计时是否进行中
     */
    public boolean isCountdownActive() {
        return countdownActive.get();
    }

    /**
     * 倒计时剩余毫秒（未在倒计时返回 0）
     */
    public long getCountdownRemainingMs() {
        if (!countdownActive.get()) return 0;
        return Math.max(0, countdownEndAt - System.currentTimeMillis());
    }

    // ── 新格式: 角色/动作索引 ───────────────────────

    public int getCurrentCharacterIndex() {
        return currentCharacterIndex.get();
    }

    public int getCurrentActionIndex() {
        return currentActionIndex.get();
    }

    public CharacterSequence getCurrentCharacterSequence() {
        if (rotation == null) return null;
        List<CharacterSequence> seqs = rotation.getCharacterSequences();
        int ci = currentCharacterIndex.get();
        if (ci < 0 || ci >= seqs.size()) return null;
        return seqs.get(ci);
    }

    public CharacterAction getCurrentAction() {
        CharacterSequence seq = getCurrentCharacterSequence();
        if (seq == null || seq.getActions() == null) return null;
        int ai = currentActionIndex.get();
        if (ai < 0 || ai >= seq.getActions().size()) return null;  // -1=等待入场, 无当前动作
        return seq.getActions().get(ai);
    }

    public int getTotalCharacters() {
        if (rotation == null || rotation.getCharacterSequences() == null) return 0;
        return rotation.getCharacterSequences().size();
    }

    /**
     * 启动入口：防重入后，有倒计时先倒数，到点（或无倒计时）走 {@link #doStart()}。
     * <p>编队/序列检查只在 {@link #doStart()} 里做——单路径，不在这里预检。
     */
    public void start() {
        if (rotation == null) {
            log.warn("未加载轴");
            overlay.toast("未加载轴", "error");
            return;
        }
        if (countdownActive.get()) {
            overlay.toast("倒计时中，请稍候", "warn");
            return;
        }
        if (running.get()) {
            overlay.toast("轴已在执行中", "warn");
            return;
        }
        long countdownMs = rotation.getStartCountdownMs();
        if (countdownMs <= 0) {
            doStart();
        } else {
            beginCountdown(countdownMs);
        }
    }

    /**
     * 进入启动倒计时：状态条逐秒显示，到 0 后在引擎线程调 {@link #doStart()}。
     */
    private void beginCountdown(long countdownMs) {
        if (!countdownActive.compareAndSet(false, true)) return;
        countdownEndAt = System.currentTimeMillis() + countdownMs;
        int totalSec = (int) Math.ceil(countdownMs / 1000.0);
        log.info("启动倒计时: {}ms ({}s)", countdownMs, totalSec);
        // 先铺角色卡（动作索引保持未开始），状态条单独刷倒数
        overlay.updateProgress(rotation, 0, -2);
        overlay.setStatus("⏳ " + totalSec + "...", "waiting");
        overlay.setEngineActive(true);
        countdownFuture = scheduler.scheduleAtFixedRate(
                this::countdownTick, 200, 200, TimeUnit.MILLISECONDS);
    }

    private void countdownTick() {
        if (!countdownActive.get()) return;
        long remain = countdownEndAt - System.currentTimeMillis();
        if (remain > 0) {
            overlay.setStatus("⏳ " + (int) Math.ceil(remain / 1000.0) + "...", "waiting");
            return;
        }
        // CAS：与 stop() 竞争时只有一方生效，保证 doStart 至多一次
        if (countdownActive.compareAndSet(true, false)) {
            cancelCountdownTask();
            doStart();
        }
    }

    private void cancelCountdownTask() {
        ScheduledFuture<?> f = countdownFuture;
        if (f != null && !f.isCancelled()) {
            f.cancel(false);
        }
        countdownFuture = null;
    }

    /**
     * 真正启动：编队/序列检查 → 置 running → 调度 tick。倒计时与直启共用此路径。
     */
    private void doStart() {
        // 编队检查
        if (rotation.getFormation() != null && !rotation.getFormation().isEmpty()) {
            FormationCheckResult checkResult = formationCheckService.check(rotation.getFormation());
            if (!checkResult.isActiveCharacterReady()) {
                overlay.toast("编队检查失败: " + checkResult.getMessage(), "error");
                log.warn("编队检查失败: {}", checkResult.getMessage());
                overlay.setStatus("● 就绪", "ready");
                return;
            }
            log.info("编队检查通过: {}", checkResult.getMessage());
        }
        List<CharacterSequence> seqs = rotation.getCharacterSequences();
        if (seqs == null || seqs.isEmpty()) {
            log.warn("轴无角色序列");
            overlay.toast("无角色序列", "error");
            overlay.setStatus("● 就绪", "ready");
            return;
        }

        running.set(true);
        paused.set(false);
        lastTriggerTime = System.currentTimeMillis();
        actionReady.set(false);
        overlay.setActionReady(false);

        currentCharacterIndex.set(0);
        // 首角色也需要入场确认
        currentActionIndex.set(-1);
        log.info("等待入场确认: {}", seqs.get(0).getCharacterName());
        // tick 间隔每次启动时读取一次，改配置后下次启动生效
        long interval = tickIntervalMs();
        log.info("开始执行轴: {} (角色数: {}, tick={}ms)", rotation.getName(), seqs.size(), interval);
        overlay.setStatus("● 执行中", "ready");
        overlay.updateProgress(rotation, 0, currentActionIndex.get());
        overlay.setEngineActive(true);
        scheduledFuture = scheduler.scheduleWithFixedDelay(
                this::tick, interval, interval, TimeUnit.MILLISECONDS);
    }

    public void stop() {
        // 倒计时中按停止 = 取消倒数（尚未 running）
        if (countdownActive.getAndSet(false)) {
            cancelCountdownTask();
        }
        running.set(false);
        if (scheduledFuture != null && !scheduledFuture.isCancelled()) {
            scheduledFuture.cancel(false);
            scheduledFuture = null;
        }
        log.info("轴已停止");
        overlay.setStatus("● 已停止", "stopped");
        overlay.setEngineActive(false);
    }

    public void pause() {
        if (!running.get()) return;   // 未启动 / 倒计时中：自然无效
        paused.set(true);
        overlay.setStatus("⏸ 已暂停", "paused");
        overlay.setEngineActive(false);
    }

    public void resume() {
        if (!running.get()) return;
        paused.set(false);
        lastTriggerTime = System.currentTimeMillis();
        overlay.setStatus("● 执行中", "ready");
        overlay.setEngineActive(true);
    }

    public void skipToNext() {
        int ai = currentActionIndex.get();
        if (ai == -1) {
            // 正在等待入场 → 跳过入场确认，直接开始动作
            currentActionIndex.set(0);
            lastTriggerTime = System.currentTimeMillis();
            actionReady.set(false);
            overlay.setActionReady(false);
            overlay.updateProgress(rotation,
                    currentCharacterIndex.get(), 0);
        } else {
            advanceAction();
        }
    }

    public void goBack() {
        int ai = currentActionIndex.decrementAndGet();
        if (ai < -1) {
            // 回退到上一个角色
            currentActionIndex.set(0);
            int prevCi = currentCharacterIndex.decrementAndGet();
            if (prevCi < 0) currentCharacterIndex.set(0);
        }
        // 回退后重新走两阶段检测，避免残留上一动作的 ready=true
        actionReady.set(false);
        overlay.setActionReady(false);
        overlay.updateProgress(rotation,
                currentCharacterIndex.get(), currentActionIndex.get());
    }

    private void tick() {
        if (!running.get() || paused.get()) return;
        try {
            tickRotation();
        } catch (Exception e) {
            log.error("tick 异常", e);
        }
    }

    /**
     * 引擎 tick 间隔：{@code wuwa.vision.engine.tick-interval-ms}，默认 80ms。
     *
     * <p>调度用的是 {@code scheduleWithFixedDelay}，所以<b>实际周期 = 本值 + 单拍耗时</b>
     * （截屏 + 模板匹配）：trigger 阶段约 80+50=130ms，入场确认阶段可达 80+600=680ms。
     * 值越小识别越灵敏但 CPU 占用越高，低于 {@link #MIN_TICK_INTERVAL_MS} 没有意义。
     */
    private long tickIntervalMs() {
        long configured = props.getEngine().getTickIntervalMs();
        long ms = Math.max(MIN_TICK_INTERVAL_MS, Math.min(MAX_TICK_INTERVAL_MS, configured));
        if (ms != configured) {
            log.warn("engine.tick-interval-ms={} 超出允许范围 [{}, {}]，按 {}ms 生效",
                    configured, MIN_TICK_INTERVAL_MS, MAX_TICK_INTERVAL_MS, ms);
        }
        return ms;
    }

    private void tickRotation() {
        List<CharacterSequence> seqs = rotation.getCharacterSequences();
        int ci = currentCharacterIndex.get();
        // 当前角色索引大于轴角色数量，判断为完成
        if (ci >= seqs.size()) {
            return;
        }
        // 获取当前索引角色信息
        CharacterSequence seq = seqs.get(ci);
        // 获取当前action索引
        int ai = currentActionIndex.get();

        // 阶段0: 等待入场确认
        if (ai == -1) {
            // 判断角色是否入场，入场后action索引改为0
            tryConfirmEntry(seq, ci);
            return;
        }

        // 阶段0.5: 判断当前角色动作是否全部完成
        List<CharacterAction> actions = seq.getActions();
        // 当前角色动作完成了就下一个角色
        if (actions == null || ai >= actions.size()) {
            // 增加角色索引，切换到下一个角色
            advanceCharacter();
            return;
        }

        // ── 阶段1: 技能就绪检测 ──
        // 获取当前action信息
        CharacterAction action = actions.get(ai);

        if (!actionReady.get()) {
            // 判断当前action的ready
            tryMarkReady(seq, action);
            // 未就绪：本拍结束，下一拍照常重试
            if (!actionReady.get()) {
                return;
            }
            // 就绪：不再空等一拍，本拍直接进入下面的 trigger 检测。
            // 悬浮框状态仍由 tryMarkReady（ACTIVE 高亮）和 advanceAction（回 PENDING）负责，
            // 调用顺序与原先跨两拍时一致，只是间隔从「至少一拍」变成「同一拍」。
        }

        // ── 阶段2: 技能使用检测 → 推进 ──
        // 平A/重击：画面无明显变化的"哑节点"，默认按固定延时推进（不依赖视觉确认）
        if (isTimedAction(action)) {
            tryAdvanceTimedAction(seq, action);
            return;
        }
        // 技能/大招/闪避等：按 trigger（图标出现/消失等）视觉检测推进
        tryTriggerAndAdvance(seq, action);
    }

    /**
     * 确认角色已出战，通过则开始执行动作
     */
    private void tryConfirmEntry(CharacterSequence seq, int ci) {
        // TODO 后续可以提速，现在是检测所有角色
        FormationCheckResult check = formationCheckService.check(rotation.getFormation());
        String activeCharacterName = check.getActiveCharacterName();
        if (Objects.equals(activeCharacterName, seq.getCharacterName())) {
            // 入场确认通过 → 开始第一个动作
            currentActionIndex.set(0);
            lastTriggerTime = System.currentTimeMillis();
            log.info("入场确认通过: {}", seq.getCharacterName());
            // 更新游戏悬浮提示窗信息
            overlay.updateProgress(rotation, ci, 0);
        }
    }

    /**
     * 检测技能是否就绪，就绪则进入 trigger 阶段。
     *
     * <p>ready 通过每个动作只会发生一次，用 INFO 打出（带置信度/阈值/策略），
     * 跑轴时据此判断当前卡在哪个阶段；未通过时每拍打 DEBUG，避免刷屏。
     */
    private void tryMarkReady(CharacterSequence seq, CharacterAction action) {
        ReadyCondition readyCondition = action.getReady();
        EvalResult result = readyCondition == null ? EvalResult.pass(null) : evaluateReady(readyCondition, action.getActionType());
        if (!result.isPassed()) {
            // readyCondition 检测失败，继续等待（下一拍照常重试）
            if (result.getDetail() != null) {
                log.debug("ready 等待 | {} · {} | {}", seq.getCharacterName(), action.getName(), result.getDetail());
            }
            return;
        }
        // readyCondition 检测成功，标记为已就绪
        actionReady.set(true);
        // 就绪时刻作为 DELAY 计时起点（提示从此刻起显示给玩家）
        lastTriggerTime = System.currentTimeMillis();
        // 通知悬浮框：当前动作进入可按状态（按钮 PENDING→ACTIVE 高亮）
        overlay.setActionReady(true);
        // 新节点从零开始累积 GONE 消抖，避免上一个节点的残留计数影响本节点
        resetGoneCountInfo();
        if (readyCondition == null) {
            // 未配置 ready = 始终就绪，只留 DEBUG，避免平A/重击类节点刷屏
            log.debug("ready 跳过（未配置）| {} · {}", seq.getCharacterName(), action.getName());
        } else {
            log.info("技能 ready 通过 | {} · {} | {}", seq.getCharacterName(), action.getName(), result.getDetail());
        }
    }

    /**
     * 检测技能是否已使用，触发则推进到下一个动作。
     *
     * <p>trigger 通过意味着动作推进，用 INFO 打出通过依据（置信度/DELAY 时长等）；
     * 未通过时每拍打 DEBUG 观测值，方便调阈值。
     */
    private void tryTriggerAndAdvance(CharacterSequence seq, CharacterAction action) {
        TriggerCondition trigger = action.getTrigger();
        EvalResult result = trigger == null ? EvalResult.pass("未配置 trigger，立即推进") : evaluateTrigger(trigger, action.getActionType());
        // 图标还在的时候(trigger的pass是要图标消失)
        if (!result.isPassed()) {
            // 本帧「图标仍在」→ 之前累积的消失次数作废，说明上一帧只是抖动
            // 未识别到且是trigger状态
            if (isGoneTrigger(trigger)) {
                resetGoneCountInfo();
            }
            if (result.getDetail() != null) {
                log.debug("trigger 等待 | {} · {} | {}", seq.getCharacterName(), action.getName(), result.getDetail());
            }
            return;
        }
        // 非 GONE 的 trigger（DELAY / ICON / NEXT_READY 等）语义明确，保持即时通过
        if (!isGoneTrigger(trigger)) {
            log.info("trigger 通过 | {} · {} | {}", seq.getCharacterName(), action.getName(), result.getDetail());
            advanceAction();
            return;
        }
        // 图标Gone判定，图片消失之后运行以下逻辑
        // GONE：单帧置信度跌破阈值可能只是光效/遮挡等渲染瞬态，需连续确认
        long now = System.currentTimeMillis();
        // 默认500ms，等待时间
        long waitingTime = goneWaitingMs();
        // 此时这里的lastTriggerTime是ready那边设置的，ready通过后设置，对比现在gone的检测时间，可以做一个延时效果
        // 本质为从图标出现起算 500ms 内不许判消失，等待500ms让图标稳定渲染
        if (waitingTime > 0 && now - lastTriggerTime < waitingTime) {
            // 图标刚出现时有一段「渐显 → 光效包裹 → 稳定」的渲染过程（实测约 51 帧 / 425ms），
            // 期间置信度会被光压到 0.3 左右，与「技能被使用」无法区分，观察期内一律不判消失。
            log.debug("GONE 观察期（还剩 {}ms，不判消失）| {} · {} | {}", waitingTime - (now - lastTriggerTime), seq.getCharacterName(), action.getName(), result.getDetail());
            return;
        }
        // 最大gone匹配次数，默认 2
        int goneConfirmMaxCount = goneConfirmSamples();
        // 两次Gone确认的间隔时间，控制两次计入之间不许挨太近
        long gapTime = goneConfirmGapMs();
        if (goneConfirmCount == 0) {
            // 第一次确认，计数+1
            goneConfirmCount = 1;
            // 上次gone确认时间，刷新
            goneConfirmLastTime = now;
        } else if (now - goneConfirmLastTime >= gapTime) {
            // 非第一次进入，且间隔时间大于100ms，计数+1
            goneConfirmCount++;
            // 上次gone确认时间，刷新
            goneConfirmLastTime = now;
        }
        // 间隔不足 gap 的重复采样不计数（防止 tick 变快后一帧之内数满）
        if (goneConfirmCount < goneConfirmMaxCount) {
            log.debug("GONE 消抖 {}/{} | {} · {} | {}", goneConfirmCount, goneConfirmMaxCount, seq.getCharacterName(), action.getName(), result.getDetail());
            return;
        }
        log.info("trigger 通过（GONE 连续确认 {} 次）| {} · {} | {}", goneConfirmCount, seq.getCharacterName(), action.getName(), result.getDetail());
        advanceAction();
    }

    private void resetGoneCountInfo() {
        goneConfirmCount = 0;
        goneConfirmLastTime = 0;
    }

    /**
     * 平A/重击节点推进 —— 画面上没有明显变化，无法视觉确认"打完了"，按固定节拍（延时）推进。
     * <p>显式配置了视觉 trigger（ICON / GONE 等）时优先走视觉检测——说明画面其实有信号；
     * 未配置 trigger 时按默认延时 {@value #DEFAULT_TIMED_ACTION_MS}ms 推进，避免提示一闪而过。
     */
    private void tryAdvanceTimedAction(CharacterSequence seq, CharacterAction action) {
        TriggerCondition trigger = action.getTrigger();
        if (isVisionTrigger(trigger)) {
            // 作者显式配置了视觉检测，尊重配置走视觉
            tryTriggerAndAdvance(seq, action);
            return;
        }
        long ms = timedDelayMs(trigger);
        long elapsed = System.currentTimeMillis() - lastTriggerTime;
        if (elapsed >= ms) {
            log.info("trigger 通过 | {} · {} | DELAY 已等待 {}ms（阈值 {}ms）", seq.getCharacterName(), action.getName(), elapsed, ms);
            advanceAction();
        }
    }

    /**
     * 是否平A/重击/跳跃/自定义节点 —— 画面无明显变化的"哑节点"，默认按固定延时推进
     */
    public static boolean isTimedAction(CharacterAction action) {
        ActionType type = action.getActionType();
        return type == ActionType.BASIC_ATTACK || type == ActionType.HEAVY_ATTACK
                || type == ActionType.JUMP || type == ActionType.CUSTOM;
    }

    /**
     * trigger 是否显式配置了视觉检测（ICON / GONE / NEXT_READY 等，非 DELAY）
     */
    private static boolean isVisionTrigger(TriggerCondition t) {
        return t != null && t.getType() != null && t.getType() != TriggerType.DELAY;
    }

    /**
     * 平A/重击节点的推进延时：取 trigger.ms，未配置时默认 {@value #DEFAULT_TIMED_ACTION_MS}ms
     */
    public static long timedDelayMs(TriggerCondition t) {
        return (t == null || t.getMs() <= 0) ? DEFAULT_TIMED_ACTION_MS : t.getMs();
    }

    /**
     * 是否 GONE 触发器 —— 唯一需要「连续确认」的语义：图标看不见 ≠ 技能已释放。
     */
    private static boolean isGoneTrigger(TriggerCondition t) {
        return t != null && t.getType() == TriggerType.GONE;
    }

    /**
     * GONE 连续确认次数（{@code wuwa.vision.engine.gone-confirm-samples}，夹紧到 1~5）。
     * <p>1 = 退回原来的单帧判定；2 = 需要连续两拍都「消失」。
     */
    private int goneConfirmSamples() {
        return Math.max(1, Math.min(5, props.getEngine().getGoneConfirmSamples()));
    }

    /**
     * 两次计入之间的最小间隔毫秒（{@code wuwa.vision.engine.gone-confirm-gap-ms}，夹紧到 0~1000）。
     */
    private long goneConfirmGapMs() {
        return Math.max(0, Math.min(1000, props.getEngine().getGoneConfirmGapMs()));
    }

    /**
     * 就绪后的 GONE 观察期毫秒（{@code wuwa.vision.engine.gone-guard-ms}，夹紧到 0~2000）。
     * <p>图标「渐显 → 光效包裹 → 稳定」期间不判消失，0 = 关闭。
     */
    private long goneWaitingMs() {
        return Math.max(0, Math.min(2000, props.getEngine().getGoneGuardMs()));
    }

    private void advanceAction() {
        int ci = currentCharacterIndex.get();
        int ai = currentActionIndex.incrementAndGet();
        List<CharacterSequence> seqs = rotation.getCharacterSequences();
        CharacterSequence seq = seqs.get(ci);
        List<CharacterAction> actions = seq.getActions();

        lastTriggerTime = System.currentTimeMillis();
        // 重置 ready 状态，准备检测下一个动作（悬浮框先回 WAITING 中间态）
        actionReady.set(false);
        overlay.setActionReady(false);

        if (ai >= actions.size()) {
            // 当前角色动作全部完成，推进下一个character
            advanceCharacter();
        } else {
            overlay.updateProgress(rotation, ci, ai);
        }
    }

    private void advanceCharacter() {
        // 增加角色索引
        int ci = currentCharacterIndex.incrementAndGet();
        lastTriggerTime = System.currentTimeMillis();
        // 重置 ready 状态，准备检测新角色的动作
        actionReady.set(false);
        overlay.setActionReady(false);

        List<CharacterSequence> seqs = rotation.getCharacterSequences();
        // 判断增加后的角色索引，是否超出，超出则完成
        if (ci >= seqs.size()) {
            onComplete();
            return;
        }
        // 需要入场确认：等待检测到目标角色出战
        currentActionIndex.set(-1);
        log.info("等待入场确认: {}", seqs.get(ci).getCharacterName());
        overlay.updateProgress(rotation, ci, -1);
    }


    /**
     * 按轴文件内容选择多尺度范围组：
     * strategy=COLOR_MASK（头像类）→ color-mask 组（不需要判断）；
     * actionType=ECHO → echo 组；其余（SKILL / ULT / DODGE / WHITE_MASK 等）→ white-mask 组。
     */
    private WuwaVisionProperties.MultiScaleConfig.ScaleProfile scaleProfileFor(ActionType actionType,
                                                                               String strategy) {
        WuwaVisionProperties.MultiScaleConfig ms = props.getMatch().getMultiScale();
        if (strategy != null && "COLOR_MASK".equalsIgnoreCase(strategy.trim())) {
            return ms.getColorMask();
        }
        if (actionType == ActionType.ECHO) {
            return ms.getEcho();
        }
        return ms.getWhiteMask();
    }

    /**
     * 日志用策略名：未配置时显示匹配器默认的 COMBINED。
     */
    private static String strategyLabel(String strategy) {
        return (strategy == null || strategy.trim().isEmpty()) ? "COMBINED" : strategy;
    }

    // ═══════════════════════════════════════════════
    //  就绪条件评估
    // ═══════════════════════════════════════════════

    /**
     * 评估就绪条件（ReadyCondition）。
     * <p>用于检测技能是否可用。
     */
    private EvalResult evaluateReady(ReadyCondition ready, ActionType actionType) {
        ReadyType type = ready.getType();
        if (type == null) return EvalResult.pass("未配置 ready 类型");
        switch (type) {
            case ICON:
                return evaluateIconReady(ready, actionType);
            default:
                return EvalResult.pass("未知 ready 类型: " + type);
        }
    }

    private EvalResult evaluateIconReady(ReadyCondition t, ActionType actionType) {
        String file = t.getFile();
        if (file == null) return EvalResult.fail();
        try {
            BufferedImage screenshot = captureByReadyCondition(t);
            String strategy = t.getStrategy();
            boolean multiScale = t.isMultiScale();
            double threshold = thresholdForReady(t);
            MatchResult r = matcher.match(screenshot, templateResource(file), templateResource(t.getMask()),
                    multiScale, scaleProfileFor(actionType, strategy), strategy, t.getExcitedColor());
            if (r == null) {
                return EvalResult.fail("ICON " + file + " 无匹配结果");
            }
            String detail = String.format("ICON %s 置信度=%.3f 阈值=%.3f 策略=%s",
                    file, r.getConfidence(), threshold, strategyLabel(strategy));
            return r.isMatch(threshold) ? EvalResult.pass(detail) : EvalResult.fail(detail);
        } catch (Exception e) {
            log.error("ready ICON 检测异常", e);
        }
        return EvalResult.fail();
    }

    private BufferedImage captureByReadyCondition(ReadyCondition t) {
        String regionName = t.getRegion();
        CaptureRegion region = regionName != null
                ? CaptureRegion.from(regionName)
                : captureRegion;
        Rectangle bounds = regionSettings.resolve(region, capture.getScreenSize());
        return capture.capture(bounds);
    }

    private double thresholdForReady(ReadyCondition t) {
        // JSON 显式 threshold 优先，缺省回退到 yml 分策略阈值（wuwa.vision.match.strategies.*）
        double v = t.getThreshold();
        return v > 0 ? v : matcher.thresholdFor(t.getStrategy());
    }

    // ═══════════════════════════════════════════════
    //  触发器评估
    // ═══════════════════════════════════════════════

    /**
     * 评估触发条件（TriggerCondition）。
     * <p>用于检测技能是否已使用。
     */
    private EvalResult evaluateTrigger(TriggerCondition trigger, ActionType actionType) {
        TriggerType type = trigger.getType();
        if (type == null) return EvalResult.pass("未配置 trigger 类型");
        switch (type) {
            case DELAY:
                return evaluateDelay(trigger);
            case ICON:
                return evaluateIcon(trigger, actionType);
            case GONE:
                return evaluateGone(trigger, actionType);
            case NEXT_READY:
                return evaluateNextReady(trigger);
            case KEY_PRESS:
                log.warn("KEY_PRESS 触发器已废弃，降级为 DELAY(800ms)。请改用 ICON 触发器。");
                return evaluateDelay(trigger);
            case ENERGY:
                return evaluateDelay(trigger); // TODO 未实现
            default:
                return EvalResult.pass("未知 trigger 类型: " + type);
        }
    }

    private EvalResult evaluateDelay(TriggerCondition t) {
        long ms = t.getMs();
        long elapsed = System.currentTimeMillis() - lastTriggerTime;
        if (elapsed < ms) {
            // 延时未到：不逐拍打日志，避免平A/重击类节点刷屏
            return EvalResult.fail();
        }
        return EvalResult.pass("DELAY 已等待 " + elapsed + "ms（阈值 " + ms + "ms）");
    }

    /**
     * 检测图标出现（ICON）—— 图标匹配成功时通过。
     * <p>日志中的置信度/阈值可直接用于调阈值。
     */
    private EvalResult evaluateIcon(TriggerCondition t, ActionType actionType) {
        String file = t.getFile();
        if (file == null) return EvalResult.fail();
        try {
            BufferedImage screenshot = captureByTrigger(t);
            String strategy = t.getStrategy();
            boolean multiScale = t.isMultiScale();
            double threshold = thresholdForTrigger(t);
            MatchResult r = matcher.match(screenshot, templateResource(file), templateResource(t.getMask()),
                    multiScale, scaleProfileFor(actionType, strategy), strategy, t.getExcitedColor());
            if (r == null) {
                return EvalResult.fail("ICON " + file + " 无匹配结果");
            }
            String detail = String.format("ICON %s 置信度=%.3f 阈值=%.3f 策略=%s",
                    file, r.getConfidence(), threshold, strategyLabel(strategy));
            return r.isMatch(threshold) ? EvalResult.pass(detail) : EvalResult.fail(detail);
        } catch (Exception e) {
            log.error("ICON 检测异常", e);
        }
        return EvalResult.fail();
    }

    /**
     * 检测图标消失（GONE）—— 匹配不到指定图标时通过。
     * <p>用于检测技能使用后图标消失的场景。
     */
    private EvalResult evaluateGone(TriggerCondition t, ActionType actionType) {
        String file = t.getFile();
        if (file == null) return EvalResult.fail();
        try {
            BufferedImage screenshot = captureByTrigger(t);
            String strategy = t.getStrategy();
            boolean multiScale = t.isMultiScale();
            double threshold = thresholdForTrigger(t);
            MatchResult r = matcher.match(screenshot, templateResource(file), templateResource(t.getMask()),
                    multiScale, scaleProfileFor(actionType, strategy), strategy, t.getExcitedColor());

            if (r == null) {
                return EvalResult.pass("GONE " + file + " 未匹配到图标（已消失）");
            }

            boolean matched = r.isMatch(threshold);
            String detail = String.format("GONE %s 置信度=%.3f 阈值=%.3f",
                    file, r.getConfidence(), threshold);
            // 匹配失败或置信度不足 = 图标消失
            return matched ? EvalResult.fail(detail + "（图标仍在）")
                    : EvalResult.pass(detail + "（图标已消失）");
        } catch (Exception e) {
            log.error("GONE 检测异常", e);
        }
        return EvalResult.fail();
    }

    /**
     * 检测下一个节点就绪（NEXT_READY）—— 检测下一个角色头像是否出现。
     * <p>用于切人场景：检测到下一个角色头像，表示切换完成。
     */
    private EvalResult evaluateNextReady(TriggerCondition t) {
        String nextCharacter = t.getNextCharacter();
        if (nextCharacter == null) return EvalResult.fail();

        // 查找下一个角色的 enterTrigger 或 portrait
        List<CharacterSequence> seqs = rotation.getCharacterSequences();
        int ci = currentCharacterIndex.get();
        CharacterSequence nextSeq = null;

        for (int i = ci + 1; i < seqs.size(); i++) {
            if (nextCharacter.equals(seqs.get(i).getCharacterName())) {
                nextSeq = seqs.get(i);
                break;
            }
        }

        if (nextSeq == null) {
            log.warn("未找到下一个角色: {}", nextCharacter);
            return EvalResult.fail();
        }

        // 通过 FormationCheckService 检测下一个角色是否出战，todo
        List<CharacterFormation> formation = new ArrayList<>();
        formation.add(new CharacterFormation()
                .setCharacterName(nextSeq.getCharacterName())
                .setPortrait(nextSeq.getPortrait())
                .setPortraitMask(nextSeq.getPortraitMask()));
        FormationCheckResult check = formationCheckService.check(formation);
        boolean arrived = Objects.equals(check.getActiveCharacterName(), nextSeq.getCharacterName());
        if (arrived) {
            return EvalResult.pass("NEXT_READY 下一角色 " + nextCharacter + " 已出场");
        }
        return EvalResult.fail("NEXT_READY 等待下一角色 " + nextCharacter
                + "（当前: " + check.getActiveCharacterName() + "）");
    }

    // ═══════════════════════════════════════════════
    //  截屏辅助
    // ═══════════════════════════════════════════════

    private BufferedImage captureByTrigger(TriggerCondition t) {
        String regionName = t.getRegion();
        CaptureRegion region = regionName != null
                ? CaptureRegion.from(regionName)
                : captureRegion;
        Rectangle bounds = regionSettings.resolve(region, capture.getScreenSize());
        return capture.capture(bounds);
    }

    private double thresholdForTrigger(TriggerCondition t) {
        // JSON 显式 threshold 优先，缺省回退到 yml 分策略阈值（wuwa.vision.match.strategies.*）
        double v = t.getThreshold();
        return v > 0 ? v : matcher.thresholdFor(t.getStrategy());
    }

    /**
     * 模板文件名 → templates/ 下资源路径。
     * <p>null 保持 null（如未配置 mask 时），由匹配器按无蒙版处理。
     */
    private String templateResource(String name) {
        return name == null ? null : TEMPLATE_DIR + name;
    }

    // ═══════════════════════════════════════════════
    //  完成
    // ═══════════════════════════════════════════════

    private void onComplete() {
        running.set(false);
        overlay.showComplete();
        log.info("轴 {} 执行完成", rotation.getName());
    }
}
