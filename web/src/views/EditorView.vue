<template>
  <div class="page-wide">
    <div class="editor-grid">
      <!-- ═══ 左侧：编队 + 图标面板 ═══ -->
      <section class="left-col">
        <div class="section-card team-card">
          <div class="panel-head">
            <div class="panel-title">编队</div>
            <span
              class="drag-tip"
              :title="
                teamNames.length
                  ? '按住角色卡拖进右侧画布可添加节点'
                  : '先在「编辑编队」里选择角色'
              "
              >{{ teamNames.length }} / {{ MAX_TEAM_MEMBERS }} 人</span
            >
          </div>
          <div class="team-panel">
            <div
              class="team-row"
              v-for="(name, i) in teamNames"
              :key="name + i"
              :class="{
                selected:
                  teamChar(name).id && teamChar(name).id === selectedCharId,
              }"
              draggable="true"
              :title="`按住拖进右侧画布可添加节点；单击查看「${name}」的技能图标`"
              @dragstart="teamDragStart($event, name)"
              @dragend="handleTeamDragEnd"
              @click="selectTeamCharacter(name)"
            >
              <span class="team-slot-badge">{{ i + 1 }}</span>
              <img
                :src="teamPortraitSrc(name)"
                @error="$event.target.style.display = 'none'"
              />
              <div class="team-row-info">
                <div class="team-row-name">{{ name }}</div>
                <div class="team-row-sub">{{ teamSub(name) }}</div>
              </div>
              <div class="team-row-actions" @click.stop>
                <n-button
                  size="tiny"
                  round
                  secondary
                  type="primary"
                  :title="addCharNodeHint(teamChar(name))"
                  @click.stop="addCharNode(teamChar(name))"
                  >添加</n-button
                >
                <n-button
                  size="tiny"
                  round
                  secondary
                  :title="`切换「${name}」的头像 / 皮肤`"
                  @click.stop="openTeamPortrait(name)"
                  >改变头像</n-button
                >
              </div>
            </div>
            <div v-if="!teamNames.length" class="drop-hint">
              还没有编队：点下面「编辑编队」选择 1~3 个角色
            </div>
          </div>
          <n-button
            size="small"
            secondary
            block
            class="team-edit-btn"
            @click="openTeamModal()"
            >{{
              teamNames.length ? "编辑编队 / 共鸣效率" : "编辑编队"
            }}</n-button
          >
        </div>

        <div class="section-card skill-card">
          <div class="panel-head">
            <div class="panel-title type-title">
              <span class="type-title-text">{{
                selectedCharName
                  ? selectedCharName + " 的技能图标"
                  : "角色技能图标"
              }}</span>
              <span class="type-badge vision">识图</span>
            </div>
            <span class="drag-tip" title="按住图标拖到右侧「轴编排」画布"
              >可拖动</span
            >
          </div>
          <div class="panel-box skill-panel">
            <div v-if="panelState === 'hint'" class="drop-hint">
              在左侧「编队」里点击角色，这里显示可拖拽的技能图标
            </div>
            <div v-else-if="panelState === 'loading'" class="drop-hint">
              加载中...
            </div>
            <div
              v-else-if="panelState === 'error'"
              class="drop-hint text-danger"
            >
              加载失败
            </div>
            <div v-else-if="panelState === 'empty'" class="drop-hint">
              该角色暂无可用图标
            </div>
            <template v-else>
              <div class="asset-item" v-for="(item, i) in panelAssets" :key="i">
                <img
                  class="asset-icon"
                  :src="item.asset.orginImageUrl || item.asset.imageUrl"
                  :title="item.title"
                  draggable="true"
                  @dragstart="assetDragStart($event, item.asset)"
                />
                <div class="label">{{ item.label }}</div>
              </div>
            </template>
          </div>
        </div>

        <div class="section-card echo-card">
          <div class="panel-head">
            <div class="panel-title type-title">
              <span class="type-title-text">声骸搜索</span>
              <span class="type-badge vision">识图</span>
            </div>
            <span class="drag-tip" title="按住声骸图标拖到右侧「轴编排」画布"
              >可拖动</span
            >
          </div>
          <n-input
            size="small"
            v-model:value="echoQuery"
            @input="renderEchoPanel"
            placeholder="输入声骸名称，如：哀声鸷"
            autocomplete="off"
          />
          <div class="panel-box echo-panel">
            <div v-if="!echoLoaded" class="drop-hint">加载中...</div>
            <div v-else-if="filteredEchoes.length === 0" class="drop-hint">
              {{ echoQuery.trim() ? "未找到匹配声骸" : "暂无声骸档案" }}
            </div>
            <div class="asset-item" v-for="(a, i) in filteredEchoes" :key="i">
              <img
                class="asset-icon"
                :src="a.orginImageUrl || a.imageUrl"
                :title="a.nameCn || a.id"
                @error="$event.target.style.opacity = 0.3"
                draggable="true"
                @dragstart="echoDragStart($event, a)"
              />
              <div class="label">{{ a.nameCn || a.id }}</div>
            </div>
          </div>
        </div>

        <div class="section-card actions-card">
          <div class="panel-head">
            <div class="panel-title type-title">
              <span class="type-title-text">通用动作</span>
              <span class="type-badge delay">延时</span>
            </div>
            <span class="drag-tip" title="按住动作图标拖到右侧「轴编排」画布"
              >可拖动</span
            >
          </div>
          <div class="d-flex gap-2 flex-wrap">
            <!-- 前端暂时隐藏 4 个通用动作（普攻/重击/跳跃/声骸），只保留「自定义」 -->
            <!--
            <div
              v-for="sa in SPECIAL_ACTIONS"
              :key="sa.actionType"
              class="special-action"
              :class="sa.cls"
              draggable="true"
              :title="`${sa.name} [${sa.key}]`"
              @dragstart="specialDragStart($event, sa)"
            >
              <img
                class="sa-icon"
                :src="iconSrc(sa.icon)"
                alt=""
                @error="$event.target.style.display = 'none'"
              />
              <span>{{ sa.name }}</span>
            </div>
            -->

            <!-- 自定义通用动作：直接拖入画布，动作名/按键默认「自定义」，入轴后在动作详情里改 -->
            <div
              class="special-action custom"
              draggable="true"
              :title="`${CUSTOM_ACTION_DEFAULT_NAME} [${CUSTOM_ACTION_DEFAULT_KEY}]（直接拖到画布；入轴后在动作详情里改名称/按键/延迟）`"
              @dragstart="specialDragStart($event, customActionPayload)"
            >
              <img
                class="sa-icon"
                :src="iconSrc(COMMON_ACTION_ICONS.CUSTOM)"
                alt=""
                @error="$event.target.style.display = 'none'"
              />
              <span>{{ CUSTOM_ACTION_DEFAULT_NAME }}</span>
            </div>
          </div>
        </div>
      </section>

      <!-- ═══ 中间：轴编辑画布 ═══ -->
      <section class="right-col">
        <div class="section-card canvas-card">
          <div class="head-row">
            <div class="head-title">
              <span class="panel-title mb-0">轴编排</span>
              <n-tag
                size="tiny"
                :bordered="false"
                :type="
                  teamNames.length >= MAX_TEAM_MEMBERS ? 'warning' : 'default'
                "
                :title="
                  teamNames.length >= MAX_TEAM_MEMBERS
                    ? '编队 3 人已满：这 3 个角色都可以反复添加节点'
                    : '当前编队人数（入场键由编队顺序决定）'
                "
                >编队 {{ teamNames.length }} / {{ MAX_TEAM_MEMBERS }}</n-tag
              >
            </div>
          </div>

          <!-- 轴基本信息 -->
          <div class="meta-row mb-3">
            <n-input
              size="small"
              v-model:value="rotationName"
              placeholder="轴名称（唯一标识）"
              :maxlength="ROTATION_NAME_MAX"
              :allow-input="isRotationNameInputAllowed"
            />
            <n-input
              size="small"
              v-model:value="rotationAuthor"
              placeholder="作者"
            />
            <n-input
              size="small"
              v-model:value="rotationVersion"
              placeholder="游戏版本"
            />
            <div class="meta-actions">
              <n-button size="small" type="success" @click="saveToManager()"
                >保存到轴管理</n-button
              >
              <n-button size="small" tertiary type="warning" @click="clearAll()"
                >清空</n-button
              >
            </div>
            <div class="meta-hint">
              轴名称即唯一标识 · 仅支持中文、字母、数字、空格、-、_（最多
              {{ ROTATION_NAME_MAX }} 字）
            </div>
          </div>

          <!-- 编队（角色 + 槽位顺序 + 共鸣效率）统一在弹框里编辑 -->
          <div
            id="seqCanvas"
            class="seq-canvas"
            :class="{ 'canvas-drop-active': canvasDropActive }"
            @dragover="handleCanvasDragOver"
            @dragleave="handleCanvasDragLeave"
            @drop="handleCanvasDrop"
          >
            <div
              v-if="rotationData.characterSequences.length === 0"
              class="drop-hint panel-box"
            >
              在左侧「编队」里点「添加」，或按住编队卡拖进画布；已添加的角色卡片可按住拖动排序
            </div>

            <div
              class="seq-node"
              :class="[
                { 'seq-node-invalid': invalidSeqIndexes.includes(si) },
                nodeDropClass(si),
              ]"
              :data-drop-hint="nodeDropHint(si)"
              draggable="true"
              v-for="(seq, si) in rotationData.characterSequences"
              :key="si"
              @dragstart="handleNodeDragStart($event, si)"
              @dragend="handleNodeDragEnd"
              @dragover="handleNodeDragOver($event, si)"
              @dragleave="handleDragLeave"
              @drop="handleNodeDrop($event, si)"
            >
              <div class="node-header">
                <span
                  class="node-grip"
                  aria-hidden="true"
                  title="按住卡片拖动，可把该角色节点拖到其他位置"
                ></span>
                <span class="seq-index" :title="`轴中的第 ${si + 1} 个角色`">
                  <span class="seq-index-hash">#</span>{{ si + 1 }}
                </span>
                <div
                  class="node-char"
                  title="点击查看该角色的技能图标"
                  @click="selectNodeCharacter(seq)"
                >
                  <img
                    v-if="seq.portrait"
                    :src="nodePortraitSrc(seq)"
                    @error="nodePortraitFallback($event, seq)"
                  />
                  <div v-else class="portrait-placeholder">?</div>
                  <span class="name">{{ seq.characterName }}</span>
                </div>
                <n-tag
                  v-if="seqSkinName(seq)"
                  size="tiny"
                  :bordered="false"
                  type="info"
                  :title="'当前使用的头像：' + seqSkinName(seq)"
                  >{{ seqSkinName(seq) }}</n-tag
                >
                <n-tag
                  v-if="statReqChip(seq.characterName)"
                  size="tiny"
                  :bordered="false"
                  type="warning"
                  title="共鸣效率达标要求"
                  >{{ statReqChip(seq.characterName) }}</n-tag
                >
                <span
                  class="enter-key-chip"
                  title="入场键 = 该角色在编队中的槽位（1/2/3），改顺序请用「编辑编队 / 共鸣效率」"
                >
                  入场键 {{ seq.enterKey || "?" }}
                </span>
                <n-checkbox
                  size="small"
                  :checked="seq.enterMode === 'INTRO'"
                  @update:checked="(v) => setEnterMode(si, v)"
                  title="勾选 = 变奏入场（悬浮框紫色）；取消 = 普通入场（冰蓝色）"
                  >变奏入场</n-checkbox
                >
                <n-button
                  class="grow-end"
                  size="small"
                  quaternary
                  type="error"
                  @click="removeCharNode(si)"
                  >✕</n-button
                >
              </div>
              <div
                class="action-slots"
                @dragover="handleDragOver($event, si)"
                @dragleave="handleDragLeave"
                @drop="handleDrop($event, si)"
              >
                <div
                  v-if="seq.actions.length === 0"
                  class="drop-hint"
                  style="width: 100%"
                >
                  从左侧拖入图标到此处
                </div>
                <div
                  class="action-slot"
                  :class="{ selected: selectedAction === a }"
                  v-for="(a, ai) in seq.actions"
                  :key="ai"
                  draggable="true"
                  @dragstart="handleSlotDragStart($event, si, ai)"
                  @dragend="handleSlotDragEnd"
                  @click="selectAction(a)"
                >
                  <button class="remove-btn" @click.stop="removeAction(si, ai)">
                    ×
                  </button>
                  <img
                    v-if="resolveActionIcon(a) && !a._iconFailed"
                    class="slot-icon"
                    :src="iconSrc(resolveActionIcon(a))"
                    @error="a._iconFailed = true"
                  />
                  <div v-else class="slot-icon placeholder">
                    {{ a.key || "?" }}
                  </div>
                  <div class="slot-label">{{ a.name || "" }}</div>
                  <div class="slot-key">[{{ a.key || "?" }}]</div>
                </div>
              </div>
            </div>
          </div>

          <!-- ═══ 选中动作详情：放在「轴编排」卡片内部底部，不再浮在画布外面遮挡 ═══ -->
          <div class="action-detail">
            <div class="panel-title">动作详情</div>
            <div class="panel-box action-info">
              <template v-if="selectedAction">
                <div class="info-row name-row">
                  <span class="info-label">动作名</span>
                  <div class="info-value strong name-edit">
                    <n-input
                      v-model:value="detailActionName"
                      size="small"
                      maxlength="30"
                      placeholder="填写动作名"
                      @blur="normalizeDetailActionName"
                    />
                    <span class="name-hint">仅修改当前轴，不影响资源库</span>
                  </div>
                </div>
                <div class="info-row compact-row">
                  <div class="info-cell key-cell">
                    <span class="info-label">按键</span>
                    <n-input
                      v-model:value="detailKey"
                      size="small"
                      class="key-edit"
                      maxlength="12"
                      placeholder="例如：E / SPACE / S"
                      @blur="normalizeDetailKey"
                    />
                  </div>
                  <div class="info-cell">
                    <span class="info-label">类型</span>
                    <span class="info-value">
                      <n-tag size="tiny" :bordered="false">
                        {{ actionTypeLabel(selectedAction.actionType) }}
                      </n-tag>
                    </span>
                  </div>
                  <div class="info-cell" v-if="detailDelay !== null">
                    <span class="info-label">延迟</span>
                    <span class="info-value delay-value">
                      <n-input-number
                        class="delay-input"
                        size="small"
                        v-model:value="detailDelay.ms"
                        :min="0"
                        :step="100"
                        style="width: 110px"
                      />
                      <span class="delay-unit">ms</span>
                    </span>
                  </div>
                  <div class="info-cell" v-if="detailReadyIcon">
                    <span
                      class="info-label"
                      title="图标出现时的匹配置信度（0.01~1），留空 = 跟随系统默认"
                      >出现阈值</span
                    >
                    <span class="info-value delay-value">
                      <n-input-number
                        class="delay-input"
                        size="small"
                        v-model:value="detailReadyThreshold"
                        :min="0.01"
                        :max="1"
                        :step="0.05"
                        :precision="2"
                        placeholder="默认"
                        style="width: 110px"
                      />
                    </span>
                  </div>
                  <div class="info-cell" v-if="detailTriggerIcon">
                    <span
                      class="info-label"
                      title="图标判定置信度（0.01~1），留空 = 跟随系统默认"
                      >{{ detailTriggerThresholdLabel }}</span
                    >
                    <span class="info-value delay-value">
                      <n-input-number
                        class="delay-input"
                        size="small"
                        v-model:value="detailTriggerThreshold"
                        :min="0.01"
                        :max="1"
                        :step="0.05"
                        :precision="2"
                        placeholder="默认"
                        style="width: 110px"
                      />
                    </span>
                  </div>
                </div>
                <div class="info-row key-hint-row">
                  <span class="key-hint">
                    按键只影响画布和悬浮窗的提示文字，不会自动按键，也不影响图标识别与推进；游戏内改键后在这里同步。
                  </span>
                  <n-button
                    v-if="keyModified"
                    size="tiny"
                    quaternary
                    @click="resetDetailKey"
                    >恢复默认 {{ defaultActionKey(selectedAction) }}</n-button
                  >
                </div>
                <div class="info-row text-row">
                  <span class="info-label">说明</span>
                  <div class="info-value text-edit">
                    <n-input
                      v-model:value="detailDescription"
                      type="textarea"
                      size="small"
                      maxlength="200"
                      :autosize="{ minRows: 1, maxRows: 3 }"
                      placeholder="填写技能说明（可选）"
                    />
                  </div>
                </div>
                <div class="info-row text-row">
                  <span class="info-label">备注</span>
                  <div class="info-value text-edit">
                    <n-input
                      v-model:value="detailNotes"
                      type="textarea"
                      size="small"
                      maxlength="100"
                      :autosize="{ minRows: 1, maxRows: 2 }"
                      placeholder="填写备注（可选）"
                    />
                  </div>
                </div>
              </template>
              <div v-else class="drop-hint">点击画布中的技能图标查看详情</div>
            </div>
          </div>
        </div>
      </section>
    </div>

    <!-- 拖拽边缘滚动提示：只跟整页能否上下滚有关，能滚才显示，进入触发区高亮 -->
    <div
      class="edge-hint edge-hint-top"
      :class="{ on: isDragging && edgeCanUp, act: edgeScrollDir < 0 }"
    >
      <span class="edge-hint-arrow">▲</span>
      <span>{{
        edgeScrollDir < 0 ? "正在向上滚动…" : "拖到此处向上滚动"
      }}</span>
    </div>
    <div
      class="edge-hint edge-hint-bottom"
      :class="{ on: isDragging && edgeCanDown, act: edgeScrollDir > 0 }"
    >
      <span class="edge-hint-arrow">▼</span>
      <span>{{
        edgeScrollDir > 0 ? "正在向下滚动…" : "拖到此处向下滚动"
      }}</span>
    </div>
    <!-- ═══ 编辑编队：3 个槽位 = 入场顺序，同时编辑共鸣效率 ═══ -->
    <n-modal
      v-model:show="teamModal.show"
      preset="card"
      class="team-modal"
      :style="{ width: '860px', maxWidth: '94vw' }"
      :title="`编辑编队 · 最多 ${MAX_TEAM_MEMBERS} 人（槽位即入场键）`"
      :bordered="false"
    >
      <div class="team-modal-body">
        <div class="team-modal-search">
          <n-input
            size="small"
            v-model:value="searchQuery"
            @input="onSearchInput"
            placeholder="搜索角色，点「加入」放到空槽位"
            autocomplete="off"
          />
          <div ref="charPanelRef" class="char-panel team-modal-char-list">
            <div v-if="searchError" class="drop-hint text-danger">搜索失败</div>
            <template v-else-if="searchResults.length > 0">
              <div
                class="char-search-result"
                v-for="c in searchResults"
                :key="c.id"
                :class="{ selected: draftHasName(c.nameCn) }"
                :title="
                  draftHasName(c.nameCn)
                    ? '该角色已在编队里'
                    : `点击把「${c.nameCn}」加入第一个空槽位`
                "
                @click="addDraftMember(c.nameCn)"
              >
                <img
                  :src="rowPortraitSrc(c)"
                  @error="$event.target.style.display = 'none'"
                />
                <div class="char-search-info">
                  <div class="char-search-name">{{ c.nameCn }}</div>
                  <div class="char-search-sub">
                    {{ c.nameEn || "" }} · {{ c.elementName || "" }}
                  </div>
                </div>
                <div class="char-actions">
                  <n-button
                    size="tiny"
                    round
                    secondary
                    type="primary"
                    :disabled="draftHasName(c.nameCn) || teamDraftFull"
                    :title="
                      draftHasName(c.nameCn)
                        ? '该角色已在编队里'
                        : teamDraftFull
                          ? '3 个槽位已满，请先清空一个槽位'
                          : `把「${c.nameCn}」加入编队`
                    "
                    @click.stop="addDraftMember(c.nameCn)"
                    >加入</n-button
                  >
                </div>
              </div>
            </template>
            <div v-else class="drop-hint">
              {{ searchQuery.trim() ? "未找到匹配角色" : "暂无角色档案" }}
            </div>
          </div>
          <div class="team-modal-tip">
            编队最多 3
            人，可以不满；点角色行右侧「加入」，角色会放进第一个空槽位。
          </div>
        </div>

        <div class="team-slots">
          <div class="team-slots-note">
            槽位 1/2/3 就是入场顺序：节点上的「入场键」=
            该角色所在槽位，与节点在轴里的位置无关。
          </div>
          <div
            v-for="(slot, i) in teamDraft"
            :key="i"
            class="team-slot-row"
            :class="{ empty: !slot.name }"
          >
            <div class="team-slot-head">
              <span class="team-slot-badge">{{ i + 1 }}</span>
              <img
                v-if="slot.name"
                :src="teamPortraitSrc(slot.name)"
                @error="$event.target.style.display = 'none'"
              />
              <div v-else class="team-slot-empty-avatar">?</div>
              <div class="team-slot-name">{{ slot.name || "空槽位" }}</div>
              <div class="team-slot-tools">
                <n-button
                  size="tiny"
                  quaternary
                  :disabled="i === 0 || !slot.name"
                  title="与上一个槽位交换顺序"
                  @click="moveDraftSlot(i, -1)"
                  >上移</n-button
                >
                <n-button
                  size="tiny"
                  quaternary
                  :disabled="i === teamDraft.length - 1 || !slot.name"
                  title="与下一个槽位交换顺序"
                  @click="moveDraftSlot(i, 1)"
                  >下移</n-button
                >
                <n-button
                  size="tiny"
                  quaternary
                  type="error"
                  :disabled="!slot.name"
                  @click="removeDraftSlot(i)"
                  >清空</n-button
                >
              </div>
            </div>
            <div v-if="slot.name" class="team-slot-stat">
              <span class="muted">共鸣效率</span>
              <n-select
                size="tiny"
                style="width: 82px"
                :options="statOpOptions"
                v-model:value="slot.op"
              />
              <n-input-number
                size="tiny"
                style="width: 130px"
                :min="0"
                :max="300"
                :show-button="false"
                placeholder="必填 0~300"
                v-model:value="slot.value"
              />
              <span class="muted">%</span>
            </div>
          </div>
          <div class="team-modal-tip">
            确定后：轴里的共鸣效率要求按编队同步；被移出编队的角色，其节点会先弹确认再删除。
          </div>
        </div>
      </div>

      <template #footer>
        <div class="team-modal-footer">
          <span class="muted" v-if="!canConfirmTeam"
            >每个已选角色都要填 0~300 的共鸣效率</span
          >
          <div class="team-modal-btns">
            <n-button size="small" @click="teamModal.show = false"
              >取消</n-button
            >
            <n-button
              size="small"
              type="primary"
              :disabled="!canConfirmTeam"
              @click="confirmTeam"
              >确定</n-button
            >
          </div>
        </div>
      </template>
    </n-modal>

    <!-- ═══ 头像 / 皮肤切换弹窗（编队卡「改变头像」入口） ═══ -->
    <n-modal
      v-model:show="portraitModal.show"
      preset="card"
      class="portrait-modal"
      :style="{ width: '660px', maxWidth: '94vw' }"
      :title="portraitModal.title"
      :bordered="false"
    >
      <div class="portrait-modal-body">
        <div v-if="portraitModal.loading" class="drop-hint">
          加载头像档案中…
        </div>
        <div
          v-for="row in portraitModal.rows"
          :key="row.characterName"
          class="portrait-row"
        >
          <div class="portrait-row-head">
            <img
              v-if="rowPreview(row)"
              class="portrait-row-avatar"
              :src="rowPreview(row)"
              @error="$event.target.style.display = 'none'"
            />
            <div v-else class="portrait-row-avatar portrait-row-avatar-empty">
              ?
            </div>
            <div class="portrait-row-info">
              <div class="portrait-row-name">{{ row.characterName }}</div>
              <div class="portrait-row-sub">
                {{ row.options.length }} 套头像
                <template v-if="row.nodeCount > 0">
                  · 影响画布中 {{ row.nodeCount }} 个节点
                </template>
                <template v-else> · 画布中暂无该角色</template>
              </div>
            </div>
          </div>

          <div v-if="!row.options.length" class="portrait-row-warn">
            未找到该角色的头像档案，无法切换（可到「资源管理」确认档案是否完整）
          </div>
          <div v-else class="portrait-options">
            <button
              v-for="(o, oi) in row.options"
              :key="o.id"
              type="button"
              class="portrait-option"
              :class="{ active: row.selectedId === o.id }"
              :title="skinLabel(o, oi) + '（' + o.id + '）'"
              @click="row.selectedId = o.id"
            >
              <img
                :src="portraitOptionSrc(o)"
                :alt="skinLabel(o, oi)"
                @error="portraitOptionFallback($event, o)"
              />
              <span class="portrait-option-name">{{ skinLabel(o, oi) }}</span>
              <span v-if="row.selectedId === o.id" class="portrait-option-check"
                >✓</span
              >
            </button>
          </div>
          <div
            v-if="row.missing && row.options.length"
            class="portrait-row-warn"
          >
            画布中当前使用的头像不在档案里（旧的或手工改过的路径），确认后会统一改成所选头像
          </div>
        </div>
      </div>

      <template #footer>
        <div class="portrait-modal-footer">
          <span class="muted"></span>
          <div class="portrait-modal-btns">
            <n-button size="small" @click="portraitModal.show = false"
              >取消</n-button
            >
            <n-button
              size="small"
              type="primary"
              :disabled="!canConfirmPortrait"
              @click="confirmPortraitPicker()"
              >确认切换</n-button
            >
          </div>
        </div>
      </template>
    </n-modal>
  </div>
</template>

<script setup>
import {
  ref,
  reactive,
  shallowReactive,
  computed,
  watch,
  onMounted,
  onUnmounted,
} from "vue";
import { useRoute, useRouter } from "vue-router";
import {
  NInput,
  NInputNumber,
  NSelect,
  NButton,
  NTag,
  NCheckbox,
  NModal,
  useMessage,
  useDialog,
} from "naive-ui";
import { editorHasContent } from "../editorState";
import {
  COMMON_ACTION_ICONS,
  iconSrc,
  resolveActionIcon,
  resolveActionTrigger,
} from "../commonActions";

// keep-alive include 依赖组件名
defineOptions({ name: "EditorView" });

const route = useRoute();
const router = useRouter();

const message = useMessage();
const dialog = useDialog();

// ═══════════════════════════════════════════
//  数据状态
// ═══════════════════════════════════════════
// 角色档案缓存：浅响应只跟踪「角色 id → 档案」这一层。
// 档案是异步拉回来的，普通对象不会触发 computed 重算，标题就一直不带名字；
// 用 shallowReactive 既能跟着更新，又不会把整份档案深代理成响应式对象
const charCache = shallowReactive({}); // characterId → CharacterDetailVO
const selectedCharId = ref(null);

// 左栏图标面板标题用：当前选中角色的名字。
// 缓存还没到时先用搜索结果里的名字兜底，避免标题先闪一下「角色技能图标」
const selectedCharName = computed(() => {
  const id = selectedCharId.value;
  if (!id) return "";
  const cached = charCache[id]?.nameCn;
  if (cached) return cached;
  const hit = searchResults.value.find((c) => c.id === id);
  return (hit && hit.nameCn) || "";
});

// 轴编排数据结构（内存中维护）
const rotationData = reactive({
  name: "",
  author: "",
  gameVersion: "2.4",
  createdAt: null,
  formation: [],
  characterSequences: [],
});

const rotationName = ref("");
const rotationAuthor = ref("");
const rotationVersion = ref("2.4");
// 当前编辑轴在轴管理中的唯一标识（轴名称）；新建时为 null
const savedRotationKey = ref(null);

// ═══════════════════════════════════════════
//  属性达标要求（共鸣效率）
// ═══════════════════════════════════════════
const statOpOptions = [
  { label: "≥", value: "GTE" },
  { label: ">", value: "GT" },
  { label: "≤", value: "LTE" },
  { label: "<", value: "LT" },
  { label: "=", value: "EQ" },
];
const STAT_OP_SYMBOLS = { GTE: "≥", GT: ">", LTE: "≤", LT: "<", EQ: "=" };

// characterName → { op, value }；编队里每个角色一条
const statReqMap = reactive({});

// 编队：按入场顺序排的 1~3 个角色名，槽位序号就是入场键。
// 轴里只能出现编队中的角色；节点在轴内的位置不影响入场键，只有编队顺序才影响
const MAX_TEAM_MEMBERS = 3;
const teamNames = ref([]);

function setStatOp(name, op) {
  const cur = statReqMap[name] || { op: "GTE", value: null };
  cur.op = op;
  statReqMap[name] = cur;
}

function setStatValue(name, value) {
  const cur = statReqMap[name] || { op: "GTE", value: null };
  cur.value = value;
  statReqMap[name] = cur;
}

function statReqFilled(name) {
  const r = statReqMap[name];
  return (
    r != null && r.value !== null && r.value !== undefined && r.value !== ""
  );
}

function statReqChip(name) {
  if (!statReqFilled(name)) return "";
  const r = statReqMap[name];
  return `${STAT_OP_SYMBOLS[r.op] || "?"}${r.value}%`;
}

// ═══════════════════════════════════════════
//  编队设置（弹框）：3 个槽位 = 入场键，附共鸣效率要求
// ═══════════════════════════════════════════
const teamModal = reactive({ show: false });
// 弹框草稿：固定 3 个槽位，空槽位用空对象占位（name 为空串），避免模板里判空
function emptyTeamSlot() {
  return { name: "", op: "GTE", value: null };
}
const teamDraft = ref([emptyTeamSlot(), emptyTeamSlot(), emptyTeamSlot()]);

/** 取角色摘要；索引还没到时退回只有名字的占位对象 */
function teamChar(name) {
  return charIndex[name] || { nameCn: name, id: null };
}

function teamPortraitSrc(name) {
  const sum = charIndex[name];
  return sum ? rowPortraitSrc(sum) : "";
}

function teamSub(name) {
  const sum = charIndex[name];
  if (!sum) return "";
  return [sum.nameEn || "", sum.elementName || ""].filter(Boolean).join(" · ");
}

async function selectTeamCharacter(name) {
  let sum = charIndex[name];
  if (!sum || !sum.id) {
    await loadAllCharacters();
    sum = charIndex[name];
  }
  if (sum && sum.id) selectCharacter(sum.id);
}

async function openTeamPortrait(name) {
  let sum = charIndex[name];
  if (!sum || !sum.id) {
    await loadAllCharacters();
    sum = charIndex[name];
  }
  if (!sum || !sum.id) {
    message.warning("找不到该角色的头像档案，请稍后重试");
    return;
  }
  openPortraitPicker(sum);
}

function openTeamModal() {
  // 用当前编队初始化 3 个槽位草稿
  const slots = [0, 1, 2].map((i) => {
    const name = teamNames.value[i];
    if (!name) return emptyTeamSlot();
    const req = statReqMap[name] || {};
    return { name, op: req.op || "GTE", value: req.value ?? null };
  });
  teamDraft.value = slots;
  teamModal.show = true;
  if (!searchResults.value.length) doSearch(true);
  if (Object.keys(charIndex).length === 0) loadAllCharacters();
}

function draftHasName(name) {
  return teamDraft.value.some((s) => s && s.name === name);
}

const teamDraftFull = computed(() => teamDraft.value.every((s) => !!s.name));

function addDraftMember(name) {
  if (!name) return;
  if (draftHasName(name)) {
    message.info(`「${name}」已在编队中`);
    return;
  }
  const idx = teamDraft.value.findIndex((s) => !s.name);
  if (idx < 0) {
    message.warning("编队最多 3 人，请先移除一个角色");
    return;
  }
  const req = statReqMap[name] || {};
  const next = teamDraft.value.slice();
  next[idx] = { name, op: req.op || "GTE", value: req.value ?? null };
  teamDraft.value = next;
}

function removeDraftSlot(i) {
  const next = teamDraft.value.slice();
  next.splice(i, 1);
  next.push(emptyTeamSlot()); // 槽位保持连续，后面的角色整体前移
  teamDraft.value = next;
}

/** 已填槽位靠前排列，空槽位统一补到末尾（草稿永远 3 个槽位） */
function compactTeamDraft(list) {
  const filled = list.filter((s) => s && s.name);
  while (filled.length < MAX_TEAM_MEMBERS) filled.push(emptyTeamSlot());
  return filled.slice(0, MAX_TEAM_MEMBERS);
}

function moveDraftSlot(i, dir) {
  const j = i + dir;
  if (j < 0 || j >= teamDraft.value.length) return;
  const next = teamDraft.value.slice();
  [next[i], next[j]] = [next[j], next[i]];
  // 空槽位被换到中间时立即压实，避免出现「空槽位 2 + 已选 3」这种奇怪状态
  teamDraft.value = compactTeamDraft(next);
}

const canConfirmTeam = computed(() =>
  teamDraft.value.every((s) => {
    if (!s || !s.name) return true;
    const v = Number(s.value);
    return (
      s.value !== null &&
      s.value !== undefined &&
      s.value !== "" &&
      Number.isFinite(v) &&
      v >= 0 &&
      v <= 300
    );
  }),
);

/** 应用编队：写回顺序 + 共鸣效率，删掉移出编队角色的节点，同步入场键 */
function applyTeam(names) {
  const next = names.slice(0, MAX_TEAM_MEMBERS);
  const dropped = teamNames.value.filter((n) => !next.includes(n));
  dropped.forEach((n) => delete statReqMap[n]);

  if (dropped.length) {
    const kept = [];
    rotationData.characterSequences.forEach((s) => {
      if (!dropped.includes(s.characterName)) {
        kept.push(s);
        return;
      }
      if (selectedAction.value && s.actions.includes(selectedAction.value)) {
        selectedAction.value = null;
      }
    });
    rotationData.characterSequences = kept;
  }

  next.forEach((name) => {
    const slot = teamDraft.value.find((s) => s && s.name === name);
    statReqMap[name] = { op: slot?.op || "GTE", value: Number(slot?.value) };
  });
  teamNames.value = next;
  syncEnterKeys();
  invalidSeqIndexes.value = findSeqConflicts().indexes;
  teamModal.show = false;
  message.success(`编队已更新：${next.join("、") || "空编队"}`);
}

function confirmTeam() {
  if (!canConfirmTeam.value) {
    message.warning("请先给每个编队角色填写 0~300 的共鸣效率要求");
    return;
  }
  const names = teamDraft.value.filter((s) => s.name).map((s) => s.name);
  const droppedNodes = rotationData.characterSequences.filter(
    (s) => !names.includes(s.characterName),
  );
  if (droppedNodes.length) {
    const droppedNames = [...new Set(droppedNodes.map((s) => s.characterName))];
    dialog.warning({
      title: "换人会删除轴上节点",
      content:
        `「${droppedNames.join("、")}」被移出编队后，轴里属于它们的 ` +
        `${droppedNodes.length} 个节点会一起删除（含已拖入的动作），确定继续吗？`,
      positiveText: "换人并删除节点",
      negativeText: "取消",
      onPositiveClick: () => applyTeam(names),
    });
    return;
  }
  applyTeam(names);
}

/** 编队顺序 = 入场键：编队变化后同步所有节点的 enterKey */
function syncEnterKeys() {
  rotationData.characterSequences.forEach((s) => {
    const i = teamNames.value.indexOf(s.characterName);
    s.enterKey = i >= 0 ? String(i + 1) : "";
  });
}

// 资产档案自带的置信度阈值（asset.match.confidenceThreshold，常见 0.75）。
// 只有 (0,1] 的有限数值才写进轴；缺失/非法时写 -1，交给运行时回退系统默认阈值。
function assetConfidenceThreshold(asset) {
  const v = Number(asset && asset.confidenceThreshold);
  return Number.isFinite(v) && v > 0 && v <= 1 ? v : -1;
}

// 生成 ready/trigger 的默认配置
// threshold: 优先取资产自带的置信度阈值（例如 0.75），不再固定 -1；
//            资产没配阈值时写 -1，运行时回退到 yml 的 wuwa.vision.match.* 系统默认阈值。
//            轴编辑器「动作详情」里可以单独修改 ready / trigger 的阈值。
// strategy:  取资产自带策略（由资源生成器按 kind 写入：PORTRAIT→COLOR_MASK，
//            其余→WHITE_MASK），缺省回退 WHITE_MASK。
function makeReadyTrigger(asset) {
  if (!asset) return {};
  return {
    type: "ICON",
    file: asset.bgrFilePath,
    mask: asset.maskFilePath || undefined,
    region: (asset.defaultRegion || "SKILL_BAR").toLowerCase(),
    threshold: assetConfidenceThreshold(asset),
    strategy: asset.strategy || "WHITE_MASK",
  };
}

function makeGoneTrigger(asset) {
  if (!asset) return {};
  return {
    type: "GONE",
    file: asset.bgrFilePath,
    mask: asset.maskFilePath || undefined,
    region: (asset.defaultRegion || "SKILL_BAR").toLowerCase(),
    threshold: assetConfidenceThreshold(asset),
    strategy: asset.strategy || "WHITE_MASK",
  };
}

// ═══════════════════════════════════════════
//  角色搜索
// ═══════════════════════════════════════════
const searchQuery = ref("");
const searchResults = ref([]);
const searchError = ref(false);
let searchTimer = null;

// 搜索列表放在「编辑编队」弹框里，滚动位置在换一批结果时才回顶
const charPanelRef = ref(null);
// 只有「换了一批搜索结果」（打字 / 清空）才回到列表顶部；
// 点选角色只是刷新高亮，结果集没变，必须保留原来的滚动位置
let resetCharScrollOnResults = false;
watch(
  searchResults,
  () => {
    const el = charPanelRef.value;
    if (el && resetCharScrollOnResults) el.scrollTop = 0;
    resetCharScrollOnResults = false;
  },
  { flush: "post" },
);

function onSearchInput() {
  clearTimeout(searchTimer);
  // 清空输入框时立刻回到全量列表，不等防抖
  if (!searchQuery.value.trim()) {
    doSearch(true);
    return;
  }
  searchTimer = setTimeout(() => doSearch(true), 300);
}

async function doSearch(resetScroll = false) {
  const q = searchQuery.value.trim();
  try {
    // 没有关键字就拉全量角色列表，刚进页面也能直接看到已有角色
    const url = q
      ? "/api/assets/characters/search?q=" + encodeURIComponent(q)
      : "/api/assets/characters";
    const resp = await fetch(url);
    const list = await resp.json();
    // 先立 flag 再赋值：watcher 是 post 刷新，赋值后才会读到
    if (resetScroll) resetCharScrollOnResults = true;
    searchResults.value = list;
    // 顺手补全 nameCn → 角色摘要索引（画布节点只存角色名，换头像时要反查 id）
    indexCharacters(list);
    searchError.value = false;
  } catch (e) {
    searchError.value = true;
  }
}

// ═══════════════════════════════════════════
//  头像 / 皮肤切换
// ═══════════════════════════════════════════
// 一个角色的头像是一组（默认皮肤 + 时装），轴 JSON 每个节点只记 portrait（*_BGR.png）
// 与 portraitMask（*_mask.png）。所以「切换头像」= 把该角色所有节点换成目标皮肤。
const charIndex = reactive({}); // nameCn → 列表项摘要
const portraitCache = reactive({}); // characterId → 头像档案数组（detail.portraits）
const portraitPick = reactive({}); // characterId → 会话内选中的头像（新增节点用）

const portraitModal = reactive({
  show: false,
  title: "",
  loading: false,
  rows: [],
});

function indexCharacters(list) {
  (list || []).forEach((c) => {
    if (c && c.nameCn) charIndex[c.nameCn] = c;
  });
}

/** 拉全量角色列表建索引（编队 / 头像弹窗要用） */
async function loadAllCharacters() {
  try {
    const resp = await fetch("/api/assets/characters");
    indexCharacters(await resp.json());
    ensureTeamPortraits();
  } catch (e) {
    // 索引失败不阻塞编辑：头像弹窗对找不到档案的角色给提示
  }
}

/** 拉某角色的头像档案（内存缓存，搜索列表 / 画布共用） */
async function loadPortraits(characterId) {
  if (!characterId) return [];
  if (portraitCache[characterId]) return portraitCache[characterId];
  let detail = charCache[characterId];
  if (!detail) {
    const resp = await fetch("/api/assets/characters/" + characterId);
    detail = await resp.json();
    charCache[characterId] = detail;
  }
  portraitCache[characterId] = detail.portraits || [];
  return portraitCache[characterId];
}

/** 皮肤显示名：档案 nameCn 优先（如「默认皮肤」「畅易阁」），
 *  生成器/手写档案没填名字时退化为「默认皮肤」/「时装 N」，完整资产 id 放在悬浮提示里 */
function skinLabel(asset, idx = 0) {
  const name = asset && asset.nameCn ? String(asset.nameCn).trim() : "";
  if (name) return name;
  return idx === 0 ? "默认皮肤" : `时装 ${idx + 1}`;
}

/** 头像套数：没有该字段的旧响应按 1 套处理 */
function portraitCountOf(c) {
  const n = Number(c && c.portraitCount);
  return Number.isFinite(n) && n > 0 ? Math.floor(n) : 1;
}

/** 搜索列表行缩略图：切过皮肤就显示所选皮肤 */
function rowPortraitSrc(c) {
  const picked = portraitPick[c.id];
  if (picked) return picked.orginImageUrl || picked.imageUrl || "";
  return c.portraitOriginUrl || c.portraitUrl || "";
}

/** 新节点用哪套头像：会话选择 > 画布中同角色已有节点 > 档案默认 */
function newCharPortrait(c) {
  const picked = portraitPick[c.id];
  if (picked) {
    return {
      portrait: extractFileFromUrl(picked.imageUrl),
      portraitMask: picked.maskUrl ? extractFileFromUrl(picked.maskUrl) : null,
    };
  }
  const existed = rotationData.characterSequences.find(
    (s) => s.characterName === c.nameCn && s.portrait,
  );
  if (existed) {
    return {
      portrait: existed.portrait,
      portraitMask: existed.portraitMask || null,
    };
  }
  return {
    portrait: c.portraitUrl ? extractFileFromUrl(c.portraitUrl) : null,
    portraitMask: c.portraitMaskUrl
      ? extractFileFromUrl(c.portraitMaskUrl)
      : null,
  };
}

/** 画布中某角色用到的所有头像模板（识别节点间不一致） */
function nodePortraitFiles(characterName) {
  const files = new Set();
  rotationData.characterSequences.forEach((s) => {
    if (s.characterName === characterName) files.add(s.portrait || "");
  });
  return Array.from(files);
}

/** 弹窗里的一行：角色 + 可选头像 + 当前选中项 */
/** 在档案里找与节点当前头像匹配的选项：节点里存的就是资产路径，直接精确匹配 */
function matchPortraitOptions(options, files) {
  const list = files.filter((f) => f);
  return options.filter((o) => list.includes(o.bgrFilePath));
}

async function buildPortraitRow(characterName, characterId) {
  const options = await loadPortraits(characterId);
  const nodeCount = rotationData.characterSequences.filter(
    (s) => s.characterName === characterName,
  ).length;
  const files = nodePortraitFiles(characterName).filter((f) => f);
  const matched = matchPortraitOptions(options, files);
  const distinct = Array.from(new Set(matched.map((o) => o.id)));
  const picked = characterId ? portraitPick[characterId] : null;
  let selectedId;
  if (distinct.length > 1) {
    selectedId = null; // 节点之间不一致，让用户重新选
  } else if (distinct.length === 1) {
    selectedId = distinct[0];
  } else if (picked) {
    selectedId = picked.id;
  } else {
    selectedId = options.length ? options[0].id : null;
  }
  return {
    characterId: characterId || null,
    characterName,
    options,
    nodeCount,
    mixed: distinct.length > 1,
    missing: files.length > 0 && matched.length === 0,
    selectedId,
  };
}

/** 行头当前头像（跟随选择变化） */
function rowPreview(row) {
  const o = row.options.find((x) => x.id === row.selectedId) || row.options[0];
  return o ? portraitOptionSrc(o) : "";
}

/** 头像选项的展示图：优先原图，BGR 只用于识别匹配，不拿来给人看 */
function portraitOptionSrc(o) {
  return (o && (o.orginImageUrl || o.imageUrl)) || "";
}

/** 原图缺失 / 404 时退回 BGR 图，避免弹窗里出现破图 */
function portraitOptionFallback(e, o) {
  const img = e.target;
  if (!img || img.dataset.fallback === "1" || !o || !o.imageUrl) return;
  img.dataset.fallback = "1";
  img.src = o.imageUrl;
}

/** 编队卡「改变头像」：列出该角色的全部头像，确认后同步到它的所有节点 */
async function openPortraitPicker(c) {
  if (!c || !c.id) return;
  portraitModal.show = true;
  portraitModal.loading = true;
  portraitModal.rows = [];
  portraitModal.title = `切换头像 · ${c.nameCn}`;
  try {
    portraitModal.rows = [await buildPortraitRow(c.nameCn, c.id)];
  } catch (e) {
    message.error("头像档案加载失败，请稍后重试");
    portraitModal.show = false;
  } finally {
    portraitModal.loading = false;
  }
}

const canConfirmPortrait = computed(
  () =>
    portraitModal.rows.length > 0 &&
    portraitModal.rows.every((r) => !r.options.length || r.selectedId),
);

/** 把某角色的所有节点换成指定头像，返回实际改动的节点数 */
function applyPortraitToNodes(characterName, asset) {
  const portrait = extractFileFromUrl(asset.imageUrl);
  const portraitMask = asset.maskUrl ? extractFileFromUrl(asset.maskUrl) : null;
  let changed = 0;
  rotationData.characterSequences.forEach((s) => {
    if (s.characterName !== characterName) return;
    if (s.portrait === portrait && s.portraitMask === portraitMask) return;
    s.portrait = portrait;
    s.portraitMask = portraitMask;
    changed += 1;
  });
  return changed;
}

function confirmPortraitPicker() {
  let changedNodes = 0;
  let pickedAny = false;
  portraitModal.rows.forEach((row) => {
    const asset = row.options.find((o) => o.id === row.selectedId);
    if (!asset) return;
    pickedAny = true;
    if (row.characterId) portraitPick[row.characterId] = asset;
    changedNodes += applyPortraitToNodes(row.characterName, asset);
  });
  portraitModal.show = false;
  if (changedNodes > 0) {
    message.success(
      `已切换头像，更新 ${changedNodes} 个节点；记得点「保存到轴管理」写进轴 JSON`,
    );
  } else if (pickedAny) {
    message.success("已记录所选头像，之后添加该角色节点时生效");
  } else {
    message.info("没有可切换的头像");
  }
}

/** 节点头的皮肤名（单套头像不显示，避免噪音） */
function seqSkinName(seq) {
  const id = charIndex[seq.characterName]
    ? charIndex[seq.characterName].id
    : null;
  const options = id ? portraitCache[id] : null;
  if (!options || options.length <= 1) return "";
  const hit = matchPortraitOptions(options, [seq.portrait])[0];
  const idx = hit ? options.indexOf(hit) : -1;
  return idx < 0 ? "" : skinLabel(hit, idx);
}

/** 画布节点头像显示哪张图：优先原图（originImageUrl），BGR 只用来做匹配识别；
 *  档案还没到时逐级退回，保证不破图 */
function nodePortraitSrc(seq) {
  if (!seq || !seq.portrait) return "";
  const bgr = "/api/assets/image?path=" + encodeURIComponent(seq.portrait);
  const sum = charIndex[seq.characterName];
  const options = sum && sum.id ? portraitCache[sum.id] : null;
  if (options && options.length) {
    const hit = matchPortraitOptions(options, [seq.portrait])[0];
    if (hit) return hit.orginImageUrl || hit.imageUrl || bgr;
  }
  // 头像档案还没拉回来：先用列表摘要里的默认皮肤原图顶上，档案到了会换成对应皮肤
  if (sum && sum.portraitOriginUrl) return sum.portraitOriginUrl;
  return bgr;
}

/** 原图文件缺失（旧档案没配 originFilePath）时退回 BGR 处理图，避免破图 */
function nodePortraitFallback(e, seq) {
  const el = e.target;
  if (!el || el.dataset.fallback) return;
  el.dataset.fallback = "1";
  el.src = "/api/assets/image?path=" + encodeURIComponent(seq.portrait);
}

/** 点头像 / 名字 = 在「搜索角色」里点这一行：选中该角色并把技能图标面板填上 */
async function selectNodeCharacter(seq) {
  const name = seq && seq.characterName;
  if (!name) return;
  let sum = charIndex[name];
  if (!sum) {
    // 从轴管理恢复的轴可能比全量索引先到，补一次索引再点
    await loadAllCharacters();
    sum = charIndex[name];
  }
  if (sum && sum.id) selectCharacter(sum.id);
}

/** 编队里的角色要显示皮肤名 → 预取头像档案（最多 3 个请求） */
function ensureTeamPortraits() {
  teamNames.value.forEach((name) => {
    const id = charIndex[name] ? charIndex[name].id : null;
    if (id) loadPortraits(id);
  });
}

watch(teamNames, ensureTeamPortraits, { deep: true });

// ═══════════════════════════════════════════
//  声骸搜索（过滤即出可拖图标，直接拖入画布）
// ═══════════════════════════════════════════
const echoQuery = ref("");
const echoAssets = ref([]);
const echoLoaded = ref(false);

const filteredEchoes = computed(() => {
  const q = echoQuery.value.trim().toLowerCase();
  return q
    ? echoAssets.value.filter(
        (a) =>
          (a.nameCn || "").toLowerCase().includes(q) ||
          (a.id || "").toLowerCase().includes(q),
      )
    : echoAssets.value;
});

function renderEchoPanel() {
  /* 过滤走 computed，此处保留占位以对应原输入事件 */
}

async function loadEchoes() {
  try {
    const resp = await fetch("/api/assets/echoes");
    echoAssets.value = await resp.json();
  } catch (e) {
    echoAssets.value = [];
  }
  echoLoaded.value = true;
}

// ═══════════════════════════════════════════
//  选中角色 → 显示图标
// ═══════════════════════════════════════════
const panelState = ref("hint"); // hint | loading | loaded | empty | error
const panelAssets = ref([]); // { asset, label, title }

async function selectCharacter(id) {
  selectedCharId.value = id;
  doSearch(); // 刷新高亮

  panelState.value = "loading";
  try {
    let detail = charCache[id];
    if (!detail) {
      const resp = await fetch("/api/assets/characters/" + id);
      detail = await resp.json();
      charCache[id] = detail;
    }

    // 图标面板：除头像外全部资源（SKILL / ATTACK / HEAVY_ATTACK / DODGE / JUMP / ULT）
    // 头像统一走「切换头像」入口，不再塞进图标面板
    const iconAssets = detail.assets.filter((a) => a.kind !== "PORTRAIT");

    const list = [];
    iconAssets.forEach((s) => {
      list.push({
        asset: s,
        label: s.nameCn || s.id,
        title: s.nameCn || s.id,
      });
    });

    panelAssets.value = list;
    panelState.value = list.length > 0 ? "loaded" : "empty";
  } catch (e) {
    panelState.value = "error";
  }
}

// ═══════════════════════════════════════════
//  拖拽数据封装（原 bindAssetDragEvents 的 dataTransfer 部分）
// ═══════════════════════════════════════════
// 拖拽载荷镜像：dragover 阶段部分浏览器读不到 dataTransfer，用它做前置校验
let currentDrag = null;

/** 取拖载荷的归属角色（asset 直接读 ownerChar；reorder 读被移动动作的） */
function payloadOwner(payload) {
  if (!payload) return null;
  if (payload.ownerChar) return payload.ownerChar;
  if (payload.type === "reorder") {
    const src = rotationData.characterSequences[payload.node];
    const moved = src && src.actions[payload.action];
    return (moved && moved.ownerChar) || null;
  }
  return null;
}

/** 角色专属图标（技能/头像、已放置的技能动作）只能进所属角色的节点；声骸/普攻等通用动作放行 */
function dragPayloadAllowed(payload, nodeIdx) {
  const seq = rotationData.characterSequences[nodeIdx];
  if (!seq || !payload) return true;
  const owner = payloadOwner(payload);
  if (payload.type === "asset" || payload.type === "reorder") {
    // 有归属标记才拦；通用动作（无 ownerChar）放行
    if (owner) return owner === seq.characterName;
  }
  return true;
}

function assetDragStart(e, asset) {
  const ownerChar =
    (selectedCharId.value && charCache[selectedCharId.value]?.nameCn) || null;
  const payload = { type: "asset", asset, ownerChar };
  currentDrag = payload;
  e.dataTransfer.setData("application/json", JSON.stringify(payload));
}

function echoDragStart(e, asset) {
  const payload = { type: "echo", asset };
  currentDrag = payload;
  e.dataTransfer.setData("application/json", JSON.stringify(payload));
}

// 通用动作面板：图标为 templates/common/ 下的相对路径（轴 JSON 里存这个，
// 显示时经 iconSrc 走 /api/assets/image 接口）
// 通用动作统一中文前缀，和角色专属技能区分
const COMMON_ACTION_PREFIX = "通用-";
const SPECIAL_ACTIONS = [
  {
    actionType: "BASIC_ATTACK",
    key: "A",
    name: `${COMMON_ACTION_PREFIX}普攻`,
    icon: COMMON_ACTION_ICONS.BASIC_ATTACK,
    cls: "atk",
  },
  {
    actionType: "HEAVY_ATTACK",
    key: "Z",
    name: `${COMMON_ACTION_PREFIX}重击`,
    icon: COMMON_ACTION_ICONS.HEAVY_ATTACK,
    cls: "heavy",
  },
  {
    actionType: "JUMP",
    key: "SPACE",
    name: `${COMMON_ACTION_PREFIX}跳跃`,
    icon: COMMON_ACTION_ICONS.JUMP,
    cls: "jump",
  },
  {
    actionType: "ECHO",
    key: "Q",
    name: `${COMMON_ACTION_PREFIX}声骸`,
    icon: COMMON_ACTION_ICONS.ECHO,
    cls: "echo",
  },
];

// ── 自定义通用动作 ─────────────────────────────
// 只存在于编辑器的「通用动作」面板：拖入即生成 actionType=CUSTOM 的动作，
// 动作名/按键默认「自定义」、延迟 500ms；入轴后在「动作详情」里按实例修改。
const CUSTOM_ACTION_DEFAULT_NAME = "自定义";
const CUSTOM_ACTION_DEFAULT_KEY = "自定义";

const customActionPayload = {
  actionType: "CUSTOM",
  key: CUSTOM_ACTION_DEFAULT_KEY,
  name: CUSTOM_ACTION_DEFAULT_NAME,
  icon: COMMON_ACTION_ICONS.CUSTOM,
  cls: "custom",
};

function specialDragStart(e, data) {
  const payload = { type: "special", ...data };
  currentDrag = payload;
  e.dataTransfer.setData("application/json", JSON.stringify(payload));
}

// ═══════════════════════════════════════════
//  选中动作详情
// ═══════════════════════════════════════════
/** 当前选中的动作对象（存引用，拖动排序后选中态不丢） */
const selectedAction = ref(null);

function selectAction(a) {
  // 再点一次取消选中
  if (selectedAction.value === a) {
    selectedAction.value = null;
    return;
  }
  // 选中时兜底：通用动作缺 trigger 就地回填，详情面板才能显示/编辑延迟
  if (!a.trigger) {
    const t = resolveActionTrigger(a);
    if (t) a.trigger = t;
  }
  selectedAction.value = a;
}

/** 详情面板「延迟」编辑绑定：仅 trigger 为 DELAY 时显示，直接改原对象 */
const detailDelay = computed(() => {
  const t = selectedAction.value?.trigger;
  return t && t.type === "DELAY" ? t : null;
});

/** 详情面板「出现阈值」：只在 ready 为图标匹配（ICON）时显示 */
const detailReadyIcon = computed(() => {
  const r = selectedAction.value?.ready;
  return r && r.type === "ICON" ? r : null;
});

/** 详情面板「消失/触发阈值」：trigger 为 GONE（图标消失）或 ICON（图标出现）时显示 */
const detailTriggerIcon = computed(() => {
  const t = selectedAction.value?.trigger;
  return t && (t.type === "GONE" || t.type === "ICON") ? t : null;
});

/** trigger 阈值标签：GONE 语义是「图标消失」，ICON 语义是「图标出现」 */
const detailTriggerThresholdLabel = computed(() =>
  selectedAction.value?.trigger?.type === "GONE" ? "消失阈值" : "触发阈值",
);

/** 条件阈值 → 输入框值：-1 / 空 = 跟随系统默认，显示为空并走 placeholder */
function conditionThresholdValue(cond) {
  const v = Number(cond && cond.threshold);
  return Number.isFinite(v) && v > 0 ? v : null;
}

/** 输入框值 → 条件阈值：清空写回 -1（跟随系统默认），其余夹到 (0,1] */
function writeConditionThreshold(cond, value) {
  if (!cond) return;
  const v = Number(value);
  cond.threshold = Number.isFinite(v) && v > 0 ? Math.min(1, v) : -1;
}

const detailReadyThreshold = computed({
  get: () => conditionThresholdValue(detailReadyIcon.value),
  set: (v) => writeConditionThreshold(detailReadyIcon.value, v),
});

const detailTriggerThreshold = computed({
  get: () => conditionThresholdValue(detailTriggerIcon.value),
  set: (v) => writeConditionThreshold(detailTriggerIcon.value, v),
});

/**
 * 详情面板「动作名」编辑绑定。
 * 只写轴内 Action 的 name，不触碰资源库档案，也不碰历史字段 skillName。
 * name 同时驱动画布槽位标签、悬浮窗按钮上方的动作名和引擎日志。
 */
const detailActionName = computed({
  get: () => {
    const a = selectedAction.value;
    return a ? a.name || "" : "";
  },
  set: (value) => {
    const a = selectedAction.value;
    if (!a) return;
    a.name = String(value ?? "").slice(0, 30);
  },
});

/**
 * 失焦时清理空名称，避免轴上出现空白卡片。
 * 空值回退到动作类型名（如「技能」「自定义」）。
 */
function normalizeDetailActionName() {
  const a = selectedAction.value;
  if (!a) return;
  const next = (a.name || "").trim();
  a.name = next || actionTypeLabel(a.actionType);
}

/**
 * 详情面板「按键」：所有动作类型都可改（游戏内改键 / 鼠标侧键等）。
 * key 只用于画布与悬浮窗的提示文字，不参与识图与推进；
 * 默认键仅用于「恢复默认」：优先取创建动作时的原始键（_defaultKey），否则按类型回退。
 */
const DEFAULT_ACTION_KEYS = {
  SKILL: "E",
  ULT: "R",
  ECHO: "Q",
  BASIC_ATTACK: "A",
  HEAVY_ATTACK: "Z",
  JUMP: "SPACE",
  DODGE: "S",
  CUSTOM: CUSTOM_ACTION_DEFAULT_KEY,
};

function defaultActionKey(a) {
  if (!a) return "?";
  return a._defaultKey || DEFAULT_ACTION_KEYS[a.actionType] || "?";
}

const keyModified = computed(() => {
  const a = selectedAction.value;
  return !!a && (a.key || "") !== defaultActionKey(a);
});

const detailKey = computed({
  get: () => selectedAction.value?.key || "",
  set: (value) => {
    const a = selectedAction.value;
    if (!a) return;
    a.key = String(value ?? "").slice(0, 12);
  },
});

/** 失焦清理空按键：回退到该动作的默认键，避免悬浮窗出现空按钮 */
function normalizeDetailKey() {
  const a = selectedAction.value;
  if (!a) return;
  const next = (a.key || "").trim();
  a.key = next || defaultActionKey(a);
}

/** 恢复创建动作时的默认按键（游戏内改键后可以改回来） */
function resetDetailKey() {
  const a = selectedAction.value;
  if (!a) return;
  a.key = defaultActionKey(a);
}

/** 详情「说明」：只改当前轴内动作，资源库档案不动 */
const detailDescription = computed({
  get: () => selectedAction.value?.description || "",
  set: (value) => {
    if (selectedAction.value) {
      selectedAction.value.description = String(value ?? "").slice(0, 200);
    }
  },
});

/** 详情「备注」：只改当前轴内动作，资源库档案不动 */
const detailNotes = computed({
  get: () => selectedAction.value?.notes || "",
  set: (value) => {
    if (selectedAction.value) {
      selectedAction.value.notes = String(value ?? "").slice(0, 100);
    }
  },
});

const ACTION_TYPE_LABELS = {
  SKILL: "技能",
  ULT: "大招",
  ECHO: "声骸",
  BASIC_ATTACK: "普攻",
  HEAVY_ATTACK: "重击",
  JUMP: "跳跃",
  DODGE: "闪避",
  CUSTOM: "自定义",
};

function actionTypeLabel(t) {
  return ACTION_TYPE_LABELS[t] || t || "—";
}

// ═══════════════════════════════════════════
//  节点管理
// ═══════════════════════════════════════════
// 保存校验发现「连续相同角色」时，标红对应节点
const invalidSeqIndexes = ref([]);

/** 角色行「＋ 添加」按钮的禁用原因；返回空串表示可添加 */
function addCharNodeBlockReason(c) {
  if (!c) return "角色信息缺失，无法添加";
  const name = c.nameCn;
  if (!name) return "角色信息缺失，无法添加";
  if (!teamNames.value.includes(name)) {
    return "该角色不在编队中，请先在「编辑编队」里加入";
  }
  const seqs = rotationData.characterSequences;
  const last = seqs[seqs.length - 1];
  if (last && last.characterName === name) {
    return "连续节点不能是同一个角色，请先添加其他角色";
  }
  return "";
}

/** 按钮悬浮提示：禁用时说明原因，可用时说明操作 */
function addCharNodeHint(c) {
  return addCharNodeBlockReason(c) || `添加「${c.nameCn}」为角色节点`;
}

/** 用编队里的角色拼一个轴节点（入场键 = 编队槽位序号） */
function buildCharNode(name, portraitInfo) {
  const teamIdx = teamNames.value.indexOf(name);
  return {
    characterName: name,
    // 入场键 = 该角色在编队中的槽位序号；与节点在轴里的位置无关
    enterKey: teamIdx >= 0 ? String(teamIdx + 1) : "",
    enterMode: "NORMAL",
    // 头像 = 该角色在编辑器中选定的皮肤（默认皮肤 / 时装），跟随切换结果
    portrait: portraitInfo.portrait,
    portraitMask: portraitInfo.portraitMask,
    enterTrigger: null,
    actions: [],
  };
}

/** 把编队角色插到轴的第 at 个位置（at = 长度时追加到末尾） */
async function insertCharNode(c, at) {
  const name = c && c.nameCn;
  if (!name) return false;
  let sum = c && c.id ? c : charIndex[name];
  if (!sum) {
    await loadAllCharacters();
    sum = charIndex[name];
  }
  const seqs = rotationData.characterSequences;
  const idx = Math.max(0, Math.min(at == null ? seqs.length : at, seqs.length));
  // 落点前后就是同一个角色 → 插进去会形成连续相同角色，直接拦下并说明原因
  const prevName = idx > 0 ? seqs[idx - 1].characterName : "";
  const nextName = idx < seqs.length ? seqs[idx].characterName : "";
  if (prevName === name || nextName === name) {
    message.warning(
      `「${name}」旁边就是它自己的节点，放进这里会出现连续相同角色；请换个位置`,
    );
    return false;
  }
  const node = buildCharNode(name, newCharPortrait(sum || { nameCn: name }));
  seqs.splice(idx, 0, node);

  // 添加后同步选中该角色：左侧技能图标面板立刻切换到它，方便直接拖图标
  if (sum && sum.id && selectedCharId.value !== sum.id) selectCharacter(sum.id);
  return true;
}

async function addCharNode(c) {
  const reason = addCharNodeBlockReason(c);
  if (reason) {
    message.warning(reason);
    return;
  }
  await insertCharNode(c, rotationData.characterSequences.length);
}

// 切换入场方式：勾选 = 变奏入场（INTRO），取消 = 普通入场（NORMAL）
function setEnterMode(idx, checked) {
  rotationData.characterSequences[idx].enterMode = checked ? "INTRO" : "NORMAL";
}

function extractFileFromUrl(url) {
  // /api/assets/image?path=xxx → xxx
  try {
    const u = new URL(url, location.origin);
    return u.searchParams.get("path");
  } catch {
    return null;
  }
}

/** 扫描连续同名节点，返回需要标红的下标与冲突对 */
function findSeqConflicts() {
  const seqs = rotationData.characterSequences;
  const indexes = [];
  const pairs = [];
  for (let i = 1; i < seqs.length; i++) {
    if (seqs[i].characterName === seqs[i - 1].characterName) {
      indexes.push(i - 1, i);
      pairs.push({ left: i - 1, right: i, name: seqs[i].characterName });
    }
  }
  return { indexes: [...new Set(indexes)], pairs };
}

function removeCharNode(idx) {
  const seqs = rotationData.characterSequences;
  const target = seqs[idx];
  const left = seqs[idx - 1];
  const right = seqs[idx + 1];
  // 删除后左右邻居同名 → 会形成连续相同角色，删除前先提醒
  if (target && left && right && left.characterName === right.characterName) {
    dialog.warning({
      title: "删除后会出现连续相同角色",
      content:
        `删除「${target.characterName}」后，第 ${idx}、${idx + 1} 个节点会都是` +
        `「${left.characterName}」。连续相同角色不能相邻，保存轴时会被校验拦下；` +
        "请在这两个节点之间插入其他角色，或删除其中一个节点后再保存。",
      positiveText: "仍然删除",
      negativeText: "取消",
      onPositiveClick: () => doRemoveCharNode(idx),
    });
    return;
  }

  dialog.warning({
    title: "删除角色节点",
    content: "确定删除该角色节点及其所有动作？",
    positiveText: "删除",
    negativeText: "取消",
    onPositiveClick: () => doRemoveCharNode(idx),
  });
}

function doRemoveCharNode(idx) {
  const [removed] = rotationData.characterSequences.splice(idx, 1);
  if (removed && removed.actions.includes(selectedAction.value)) {
    selectedAction.value = null;
  }
  // 该角色最后一个节点被删时，一并清掉它的属性要求
  if (
    removed &&
    !rotationData.characterSequences.some(
      (s) => s.characterName === removed.characterName,
    )
  ) {
    delete statReqMap[removed.characterName];
  }
}

// ═══════════════════════════════════════════
//  角色卡片（节点）整卡拖动排序
// ═══════════════════════════════════════════
const draggingNodeIdx = ref(-1); // 正在拖动的节点下标
const nodeInsertAt = ref(-1); // 预计插入位置 0..len（-1 = 不在落点区域）
const nodeDropInvalid = ref(false); // 该落点是否会造成连续相同角色
const nodeHoverIdx = ref(-1); // 指针当次停留的节点，用于展示拦截原因
const canvasDropActive = ref(false); // 编队角色正拖到画布空白处，提示可落点

/** 相邻重复的角色名集合（与标红 / 保存校验同一个判定） */
function duplicateNodeNames(names) {
  const dup = new Set();
  for (let i = 1; i < names.length; i++) {
    if (names[i] === names[i - 1]) dup.add(names[i]);
  }
  return dup;
}

/** 试算把 from 处的节点移到 insertAt 后的顺序；返回 null 表示位置没变 */
function previewNodeMove(from, insertAt) {
  const seqs = rotationData.characterSequences;
  if (from < 0 || from >= seqs.length) return null;
  const to = insertAt > from ? insertAt - 1 : insertAt;
  if (to < 0 || to >= seqs.length || to === from) return null;
  const beforeNames = seqs.map((s) => s.characterName);
  const names = [...beforeNames];
  const [name] = names.splice(from, 1);
  names.splice(to, 0, name);
  // 只拦截「这次拖动新制造出来的」连续相同角色：
  // 轴本身已经存在连续相同角色时，仍然允许用户拖动去调整（保存时统一标红校验）
  const existed = duplicateNodeNames(beforeNames);
  const conflict = [...duplicateNodeNames(names)].some((n) => !existed.has(n));
  return { to, conflict };
}

/** 节点卡片的拖动视觉状态：插入线 / 悬停高亮 / 非法拦截 */
function nodeDropClass(si) {
  const total = rotationData.characterSequences.length;
  const at = nodeInsertAt.value;
  const lineTop = at === si;
  const lineBottom = at === total && si === total - 1;
  return {
    "node-dragging": draggingNodeIdx.value === si,
    "node-drop-hover": nodeHoverIdx.value === si && !nodeDropInvalid.value,
    "node-drop-top": lineTop,
    "node-drop-bottom": lineBottom,
    "node-drop-blocked": nodeDropInvalid.value && (lineTop || lineBottom),
    "node-drop-warn": nodeDropInvalid.value && nodeHoverIdx.value === si,
  };
}

/** 非法落点的原因文案，由 CSS attr() 渲染在卡片底部 */
function nodeDropHint(si) {
  return nodeDropInvalid.value && nodeHoverIdx.value === si
    ? "移动到此位置会出现连续相同角色，松开无效"
    : null;
}

function handleNodeDragStart(e, si) {
  // 图标拖动、按钮 / 复选框等交互元素自己处理，卡片不抢
  if (currentDrag) return;
  if (
    e.target.closest(".action-slots, .action-slot, button, input, .n-checkbox")
  )
    return;
  const payload = { type: "node", node: si };
  currentDrag = payload;
  draggingNodeIdx.value = si;
  e.dataTransfer.effectAllowed = "move";
  e.dataTransfer.setData("application/json", JSON.stringify(payload));
}

function handleNodeDragEnd() {
  // 非法落点松手时浏览器不会派发 drop，这里补一条提示说明为什么没生效
  if (nodeDropInvalid.value) {
    message.warning("移动后会出现连续相同角色的节点！");
  }
  resetNodeDragState();
}

function resetNodeDragState() {
  draggingNodeIdx.value = -1;
  nodeInsertAt.value = -1;
  nodeDropInvalid.value = false;
  nodeHoverIdx.value = -1;
  canvasDropActive.value = false;
}

function handleNodeDragOver(e, si) {
  const type = currentDrag && currentDrag.type;
  if (type !== "node" && type !== "char") return;
  e.preventDefault();
  const el = e.currentTarget;
  const rect = el.getBoundingClientRect();
  // 落在卡片上半 → 插到它前面；下半 → 插到它后面
  const insertAt = e.clientY > rect.top + rect.height / 2 ? si + 1 : si;
  // 从编队拖进来的是新节点，插到哪里都合法，只需提示插入线
  const plan =
    type === "node" ? previewNodeMove(currentDrag.node, insertAt) : null;
  const seqs = rotationData.characterSequences;
  const prevName = insertAt > 0 ? seqs[insertAt - 1]?.characterName : "";
  const nextName = insertAt < seqs.length ? seqs[insertAt]?.characterName : "";
  nodeHoverIdx.value = si;
  nodeInsertAt.value = insertAt;
  nodeDropInvalid.value =
    type === "char"
      ? prevName === currentDrag.name || nextName === currentDrag.name
      : !!(plan && plan.conflict);
  // 非法落点直接禁止放下：浏览器显示禁止光标，卡片底部红条说明原因
  e.dataTransfer.dropEffect = nodeDropInvalid.value
    ? "none"
    : type === "char"
      ? "copy"
      : "move";
}

function handleNodeDrop(e, si) {
  const type = currentDrag && currentDrag.type;
  if (type !== "node" && type !== "char") return;
  e.preventDefault();
  const el = e.currentTarget;
  const rect = el.getBoundingClientRect();
  const insertAt = e.clientY > rect.top + rect.height / 2 ? si + 1 : si;

  if (type === "char") {
    const name = currentDrag.name;
    const seqs0 = rotationData.characterSequences;
    const idx = Math.max(0, Math.min(insertAt, seqs0.length));
    const prevName = idx > 0 ? seqs0[idx - 1].characterName : "";
    const nextName = idx < seqs0.length ? seqs0[idx].characterName : "";
    resetNodeDragState();
    if (prevName === name || nextName === name) {
      message.warning(
        `「${name}」旁边就是它自己的节点，放进这里会出现连续相同角色`,
      );
      return;
    }
    insertCharNode(charIndex[name] || { nameCn: name, id: null }, idx);
    return;
  }

  const plan = previewNodeMove(currentDrag.node, insertAt);
  const from = currentDrag.node;
  resetNodeDragState();
  if (!plan) return; // 原地放下，不动
  if (plan.conflict) {
    message.warning("移动后会出现连续相同角色的节点！");
    return;
  }
  const seqs = rotationData.characterSequences;
  const [moved] = seqs.splice(from, 1);
  seqs.splice(plan.to, 0, moved);
  invalidSeqIndexes.value = findSeqConflicts().indexes;
  message.success(`已把「${moved.characterName}」移到第 ${plan.to + 1} 个节点`);
}

// ── 左侧编队卡拖进画布 ─────────────────────────
function teamDragStart(e, name) {
  if (!name) return;
  // 按钮点击不启动拖拽（「添加」「改变头像」自己处理）
  if (e.target.closest("button, input, .n-button")) return;
  const payload = { type: "char", name };
  currentDrag = payload;
  e.dataTransfer.effectAllowed = "copy";
  e.dataTransfer.setData("application/json", JSON.stringify(payload));
  e.dataTransfer.setData("text/plain", name);
}

function handleTeamDragEnd() {
  // 非法落点松手时浏览器不派发 drop，这里补一条提示说明为什么没生效
  if (nodeDropInvalid.value) {
    message.warning("放到这里会和旁边的角色连续，换个位置试试");
  }
  currentDrag = null;
  resetNodeDragState();
}

/** 落在节点卡片上时让节点处理器决定插入位置；空白处追加到末尾 */
function handleCanvasDragOver(e) {
  if (!currentDrag || currentDrag.type !== "char") return;
  if (e.target.closest(".seq-node")) {
    canvasDropActive.value = false;
    return;
  }
  e.preventDefault();
  e.dataTransfer.dropEffect = "copy";
  canvasDropActive.value = true;
}

function handleCanvasDragLeave(e) {
  if (e.relatedTarget && e.currentTarget.contains(e.relatedTarget)) return;
  canvasDropActive.value = false;
}

function handleCanvasDrop(e) {
  if (!currentDrag || currentDrag.type !== "char") return;
  e.preventDefault();
  canvasDropActive.value = false;
  // 落在节点卡片上时由节点自己处理（插到卡片前/后）
  if (e.target.closest(".seq-node")) return;
  const name = currentDrag.name;
  currentDrag = null;
  insertCharNode(
    charIndex[name] || { nameCn: name, id: null },
    rotationData.characterSequences.length,
  );
}

function removeAction(nodeIdx, actionIdx) {
  const actions = rotationData.characterSequences[nodeIdx].actions;
  const [removed] = actions.splice(actionIdx, 1);
  if (selectedAction.value === removed) selectedAction.value = null;
}

// ═══════════════════════════════════════════
//  已放入图标的拖动排序
// ═══════════════════════════════════════════
function handleSlotDragStart(e, nodeIdx, actionIdx) {
  e.dataTransfer.effectAllowed = "move";
  const payload = {
    type: "reorder",
    node: nodeIdx,
    action: actionIdx,
  };
  currentDrag = payload;
  e.dataTransfer.setData("application/json", JSON.stringify(payload));
  e.currentTarget.classList.add("dragging");
}

function handleSlotDragEnd(e) {
  currentDrag = null;
  e.currentTarget.classList.remove("dragging");
  document.querySelectorAll(".action-slots").forEach((c) => {
    c.classList.remove("drag-over");
    c.classList.remove("drag-blocked");
    delete c.dataset.blockedHint;
    clearInsertIndicator(c);
  });
}

function clearInsertIndicator(container) {
  container.querySelectorAll(".action-slot").forEach((el) => {
    el.classList.remove("insert-before", "insert-after");
  });
}

// 计算插入位置：找最近的图标，按落点在其左/右侧决定插入到它前面还是后面
// （flex 换行布局下用「最近邻」比单纯按 X 排序更准）
function getInsertIndex(container, x, y) {
  const slots = Array.from(container.querySelectorAll(".action-slot"));
  if (slots.length === 0) return 0;

  let best = 0,
    bestDist = Infinity;
  slots.forEach((el, i) => {
    const r = el.getBoundingClientRect();
    const dx = x - (r.left + r.width / 2);
    const dy = y - (r.top + r.height / 2);
    const d = dx * dx + dy * dy;
    if (d < bestDist) {
      bestDist = d;
      best = i;
    }
  });

  const r = slots[best].getBoundingClientRect();
  return x < r.left + r.width / 2 ? best : best + 1;
}

function updateInsertIndicator(container, x, y) {
  clearInsertIndicator(container);
  const slots = Array.from(container.querySelectorAll(".action-slot"));
  const idx = getInsertIndex(container, x, y);
  if (slots.length === 0) return idx;
  if (idx >= slots.length)
    slots[slots.length - 1].classList.add("insert-after");
  else slots[idx].classList.add("insert-before");
  return idx;
}

// ═══════════════════════════════════════════
//  拖放处理
// ═══════════════════════════════════════════

// ── 拖拽中靠近边缘自动滚动 ──────────────────
// 原生 DnD 期间滚轮事件不派发，只能在 dragover 里
// 检测指针贴近视口边缘时程序化滚动。
// 只滚整页（不介入各卡片内部滚动）：宽屏编辑页锁一屏、
// 页面本就滚不动，自然不会出现提示也不空转；
// 窄屏文档流下页面可滚，才滚动并显示提示。
const EDGE_ZONE = 80; // 视口上/下边缘触发区高度 px
const EDGE_MAX_SPEED = 14; // 贴边最大速度 px/帧
let edgeRaf = 0;
let edgeVel = 0; // 当前滚动速度（负=向上）
const isDragging = ref(false); // 是否有拖拽进行中（控制边缘提示条显隐）
const edgeScrollDir = ref(0); // 当前滚动方向（-1 上 / 0 无 / 1 下，控制提示条高亮）
// 上/下两条提示互相独立：只有页面该方向确实还滚得动才显示
const edgeCanUp = ref(false);
const edgeCanDown = ref(false);

function pageCanScroll(up) {
  const el = document.scrollingElement || document.documentElement;
  if (!el) return false;
  return up
    ? el.scrollTop > 0
    : el.scrollTop + el.clientHeight < el.scrollHeight - 1;
}

function refreshEdgeHints() {
  edgeCanUp.value = isDragging.value && pageCanScroll(true);
  edgeCanDown.value = isDragging.value && pageCanScroll(false);
}

function edgeScrollTick() {
  edgeRaf = 0;
  if (edgeVel === 0) {
    edgeScrollDir.value = 0;
    refreshEdgeHints();
    return;
  }
  const up = edgeVel < 0;
  const beforeY = window.scrollY;
  if (pageCanScroll(up)) window.scrollBy(0, edgeVel);
  if (Math.abs(window.scrollY - beforeY) <= 0.5) {
    // 页面该方向已滚到头：停掉 rAF 不空转，提示条同步消失
    edgeVel = 0;
    edgeScrollDir.value = 0;
    refreshEdgeHints();
    return;
  }
  edgeScrollDir.value = edgeVel > 0 ? 1 : -1;
  refreshEdgeHints();
  edgeRaf = requestAnimationFrame(edgeScrollTick);
}

function stopEdgeScroll() {
  edgeVel = 0;
  edgeScrollDir.value = 0;
  if (edgeRaf) {
    cancelAnimationFrame(edgeRaf);
    edgeRaf = 0;
  }
  refreshEdgeHints();
}

function onEdgeDragOver(e) {
  // 我们自己的拖拽：整页放行，去掉浏览器默认的「禁止」光标。
  // action-slots 已 preventDefault 的（含角色不匹配的 blocked，其
  // dropEffect="none" 仍会显示禁止）走 defaultPrevented 分支，不覆盖。
  if (currentDrag) {
    isDragging.value = true; // 兜底：dragstart 未捕获到时靠首个 dragover 恢复
    if (!e.defaultPrevented) {
      e.preventDefault();
      e.dataTransfer.dropEffect = "move";
    }
  }
  // 原生拖拽（图片等）不介入
  if (!isDragging.value) return;

  const y = e.clientY;
  const h = window.innerHeight;
  let v = 0;
  if (y < EDGE_ZONE) v = -EDGE_MAX_SPEED * (1 - y / EDGE_ZONE);
  else if (y > h - EDGE_ZONE) v = EDGE_MAX_SPEED * (1 - (h - y) / EDGE_ZONE);
  v = Math.round(v);
  // 页面该方向已滚到头：不虚报高亮，也不空转 rAF
  if (v !== 0 && !pageCanScroll(v < 0)) v = 0;

  refreshEdgeHints();
  edgeScrollDir.value = v > 0 ? 1 : v < 0 ? -1 : 0;
  if (v === edgeVel) return;
  edgeVel = v;
  if (edgeVel !== 0 && !edgeRaf)
    edgeRaf = requestAnimationFrame(edgeScrollTick);
}

function onDocDragStart() {
  // 仅业务拖拽（dragstart 已装载 currentDrag）显示提示条；
  // 误拖页面图片等原生拖拽不打扰用户
  isDragging.value = !!currentDrag;
  refreshEdgeHints();
}

function onDocDragEnd() {
  isDragging.value = false;
  currentDrag = null; // 防止拖拽结束后残留，影响下次原生拖拽的光标判断
  resetNodeDragState();
  stopEdgeScroll();
}

function onDocDragLeave(e) {
  // 指针拖出浏览器窗口时停滚，回来后 dragover 会重新触发
  if (e.relatedTarget == null) stopEdgeScroll();
}
// ── 边缘自动滚动 END ────────────────────────

function handleDragOver(e, nodeIdx) {
  // 卡片整体拖动、编队卡拖入由 .seq-node 上的处理器负责，动作槽不参与
  if (
    currentDrag &&
    (currentDrag.type === "node" || currentDrag.type === "char")
  )
    return;
  e.preventDefault();
  const container = e.currentTarget;
  const seq = rotationData.characterSequences[nodeIdx];
  // 图标与目标节点角色不匹配：禁止落下，节点上盖一层提示
  if (currentDrag && !dragPayloadAllowed(currentDrag, nodeIdx)) {
    e.dataTransfer.dropEffect = "none";
    container.classList.remove("drag-over");
    container.classList.add("drag-blocked");
    const owner = payloadOwner(currentDrag);
    container.dataset.blockedHint = owner
      ? `「${owner}」的图标不能放入此节点`
      : "该图标不能放入此节点";
    clearInsertIndicator(container);
    return;
  }
  container.classList.remove("drag-blocked");
  delete container.dataset.blockedHint;
  e.dataTransfer.dropEffect = "move";
  container.classList.add("drag-over");
  updateInsertIndicator(container, e.clientX, e.clientY);
}

function handleDragLeave(e) {
  const container = e.currentTarget;
  // 移动到容器内部子元素时不算离开
  if (e.relatedTarget && container.contains(e.relatedTarget)) return;
  container.classList.remove("drag-over");
  container.classList.remove("drag-blocked");
  delete container.dataset.blockedHint;
  clearInsertIndicator(container);
  // 卡片拖动离开节点：收起插入线与拦截提示
  if (
    container.classList.contains("seq-node") &&
    (currentDrag?.type === "node" || currentDrag?.type === "char")
  ) {
    nodeHoverIdx.value = -1;
    nodeInsertAt.value = -1;
    nodeDropInvalid.value = false;
  }
}

function handleDrop(e, nodeIdx) {
  // 卡片整体拖动、编队卡拖入交给 .seq-node 的 handleNodeDrop
  if (
    currentDrag &&
    (currentDrag.type === "node" || currentDrag.type === "char")
  )
    return;
  e.preventDefault();
  const container = e.currentTarget;
  container.classList.remove("drag-over");
  container.classList.remove("drag-blocked");
  delete container.dataset.blockedHint;

  let data;
  try {
    data = JSON.parse(e.dataTransfer.getData("application/json"));
  } catch {
    return;
  }

  const seq = rotationData.characterSequences[nodeIdx];
  if (!seq) return;

  // 角色专属图标不能放进别的角色节点
  if (!dragPayloadAllowed(data, nodeIdx)) {
    const owner = payloadOwner(data);
    message.warning(
      `「${owner}」的图标不能放进「${seq.characterName}」的节点！`,
    );
    clearInsertIndicator(container);
    return;
  }

  // 已放入的图标在节点内（或跨节点）移动位置
  if (data.type === "reorder") {
    const src = rotationData.characterSequences[data.node];
    if (!src || !src.actions[data.action]) return;

    let insertIdx = getInsertIndex(container, e.clientX, e.clientY);
    const [moved] = src.actions.splice(data.action, 1);
    // 同节点内向前移动时，移除自身会让目标下标左移一位
    if (data.node === nodeIdx && data.action < insertIdx) insertIdx--;
    insertIdx = Math.max(0, Math.min(insertIdx, seq.actions.length));
    seq.actions.splice(insertIdx, 0, moved);

    clearInsertIndicator(container);
    return;
  }

  let action;
  if (data.type === "asset") {
    const asset = data.asset;
    // 图标 kind → 轴节点类型 / 兜底按键；asset.skillKey 优先
    // 兜底值与后端资源库生成器（CharacterJsonGenerator.toSkillKey）保持一致：DODGE=S
    const keyMap = {
      SKILL: "E",
      ATTACK: "A",
      HEAVY_ATTACK: "Z",
      DODGE: "S",
      JUMP: "SPACE",
      ULT: "R",
      PORTRAIT: "E",
    };
    const actionTypeMap = {
      ATTACK: "BASIC_ATTACK",
      HEAVY_ATTACK: "HEAVY_ATTACK",
      DODGE: "DODGE",
      JUMP: "JUMP",
      ULT: "ULT",
    };
    const actionType = actionTypeMap[asset.kind] || "SKILL";
    const defaultKey = asset.skillKey || keyMap[asset.kind] || "E";
    action = {
      id: seq.actions.length + 1,
      // 运行时字段：标记图标归属角色，禁止跨角色移动；不导出
      ownerChar: data.ownerChar || null,
      // 运行时字段：创建时的默认键，「恢复默认」用；不导出
      _defaultKey: defaultKey,
      key: defaultKey,
      name: asset.nameCn || asset.id || "",
      description: asset.description || "",
      notes: asset.notes || "",
      actionType,
      icon: asset.orginImageUrl || asset.imageUrl,
      assetFile: asset.bgrFilePath,
      assetMaskFile: asset.maskFilePath,
      assetStrategy: asset.strategy,
      assetRegion: asset.defaultRegion,
      ready: makeReadyTrigger(asset),
      trigger: makeGoneTrigger(asset),
    };
  } else if (data.type === "echo") {
    const asset = data.asset;
    const defaultKey = asset.skillKey || "Q";
    action = {
      id: seq.actions.length + 1,
      // 运行时字段：创建时的默认键，「恢复默认」用；不导出
      _defaultKey: defaultKey,
      key: defaultKey,
      name: asset.nameCn || asset.id || "声骸",
      description: asset.description || "",
      notes: asset.notes || "",
      actionType: "ECHO",
      icon: asset.orginImageUrl || asset.imageUrl,
      assetFile: asset.bgrFilePath,
      assetMaskFile: asset.maskFilePath,
      assetStrategy: asset.strategy,
      assetRegion: asset.defaultRegion,
      ready: makeReadyTrigger(asset),
      trigger: makeGoneTrigger(asset),
    };
  } else if (data.type === "special") {
    const defaultKey = data.key;
    action = {
      id: seq.actions.length + 1,
      // 运行时字段：创建时的默认键，「恢复默认」用；不导出
      _defaultKey: defaultKey,
      key: defaultKey,
      name: data.name,
      description: "",
      notes: "",
      actionType: data.actionType,
      icon: data.icon || null,
      assetFile: null,
      assetMaskFile: null,
      assetStrategy: null,
      assetRegion: null,
      ready: null,
      // 通用动作（普攻/重击/跳跃/声骸/自定义）一律默认 DELAY 推进
      trigger: resolveActionTrigger({ actionType: data.actionType }),
    };
  } else {
    return;
  }

  // 从左侧新拖入的图标也按落点位置插入
  const insertIdx = getInsertIndex(container, e.clientX, e.clientY);
  seq.actions.splice(insertIdx, 0, action);
  clearInsertIndicator(container);
}

// ═══════════════════════════════════════════
//  JSON 构建 / 保存到轴管理
// ═══════════════════════════════════════════
/** 校验 + 构建轴 JSON；校验不通过弹提示并返回 null，通过返回格式化字符串 */
function buildRotationJson() {
  // ── 导出前兜底校验 ──
  const seqs = rotationData.characterSequences;
  invalidSeqIndexes.value = [];

  // 规则1：轴里的角色必须来自编队（编队最多 3 人，由「编辑编队」弹框保证）
  const team = teamNames.value.slice(0, MAX_TEAM_MEMBERS);
  if (!team.length && seqs.length) {
    message.warning(
      "轴里还有角色节点，但编队是空的；请先点「编辑编队」设置角色",
    );
    return null;
  }
  const outsider = seqs.find((s) => !team.includes(s.characterName));
  if (outsider) {
    message.warning(
      `角色「${outsider.characterName}」不在当前编队中；请先编辑编队，把它加回编队或删除其节点`,
    );
    return null;
  }

  // 规则2：连续节点不能是同一角色 —— 标红具体节点，并说明怎么改
  const { indexes: conflictIndexes, pairs: conflictPairs } = findSeqConflicts();
  invalidSeqIndexes.value = conflictIndexes;
  if (conflictPairs.length) {
    const detail = conflictPairs
      .map((p) => `第 ${p.left + 1}、${p.right + 1} 个节点都是「${p.name}」`)
      .join("；");
    message.warning(
      `检测到连续相同角色：${detail}。连续相同角色不能相邻，` +
        "请在这两个节点之间插入其他角色，或删除其中一个节点后再保存。",
    );
    return null;
  }

  // 规则3：编队里每个角色都必须填共鸣效率，且是 0~300 的数字
  for (const name of team) {
    if (!statReqFilled(name)) {
      message.warning(
        `「${name}」的共鸣效率要求未填写，编队里每个角色都必须填！`,
      );
      return null;
    }
    const v = Number(statReqMap[name].value);
    if (!Number.isFinite(v) || v < 0 || v > 300) {
      message.warning(
        `「${name}」的共鸣效率要求需为 0~300 的数字，当前：${statReqMap[name].value}`,
      );
      return null;
    }
  }

  rotationData.name = rotationName.value || "未命名轴";
  rotationData.author = rotationAuthor.value || "Anonymous";
  rotationData.gameVersion = rotationVersion.value || "2.4";

  // formation 按编队顺序（不再是节点首次出现顺序）：槽位 1/2/3 = 入场键
  syncEnterKeys();
  rotationData.formation = team.map((name) => {
    const seq = seqs.find((s) => s.characterName === name && s.portrait);
    const sum = charIndex[name];
    const portrait = seq
      ? seq.portrait
      : sum && sum.portraitUrl
        ? extractFileFromUrl(sum.portraitUrl)
        : null;
    const mask = seq
      ? seq.portraitMask || undefined
      : sum && sum.portraitMaskUrl
        ? extractFileFromUrl(sum.portraitMaskUrl)
        : undefined;
    return { characterName: name, portrait, portraitMask: mask };
  });

  // 构建输出格式
  const output = {
    name: rotationData.name,
    author: rotationData.author,
    gameVersion: rotationData.gameVersion,
    // 更新已有轴时带上创建时间，后端据此在改名/迁移文件时保留原创建时间
    createdAt: rotationData.createdAt || undefined,
    statRequirements: team.map((name) => {
      const r = statReqMap[name];
      return {
        characterName: name,
        stat: "ENERGY_REGEN",
        op: r.op || "GTE",
        value: Number(r.value),
      };
    }),
    formation: rotationData.formation,
    characterSequences: rotationData.characterSequences.map((seq, si) => ({
      characterName: seq.characterName,
      enterKey: seq.enterKey,
      enterMode: seq.enterMode === "INTRO" ? "INTRO" : "NORMAL",
      portrait: seq.portrait || undefined,
      portraitMask: seq.portraitMask || undefined,
      enterTrigger: seq.enterTrigger || undefined,
      actions: seq.actions.map((a, ai) => {
        const action = {
          id: ai + 1,
          key: a.key,
          name: a.name,
          // 历史字段：原样透传，不再由详情面板写入
          skillName: a.skillName || null,
          description: a.description || null,
          notes: a.notes || null,
          actionType: a.actionType,
          icon: resolveActionIcon(a),
        };
        if (a.ready) action.ready = cleanCondition(a.ready);
        const trigger = resolveActionTrigger(a);
        if (trigger) action.trigger = cleanCondition(trigger);
        return action;
      }),
    })),
  };

  // 删除 undefined 字段
  return JSON.stringify(output, (k, v) => (v === undefined ? null : v), 2);
}

/** 轴名称 = 轴在轴管理中的唯一标识，同时也是存储文件名 */
const ROTATION_NAME_MAX = 40;
const ROTATION_NAME_PATTERN = /^[\p{L}\p{N} _-]+$/u;
const ROTATION_RESERVED_NAMES = /^(con|prn|aux|nul|com[1-9]|lpt[1-9])$/i;

/** 校验轴名称；返回错误文案，空串表示合法 */
function validateRotationName(name) {
  if (!name) return "请先填写轴名称，轴名称将作为轴管理中的唯一标识！";
  if ([...name].length > ROTATION_NAME_MAX) {
    return `轴名称不能超过 ${ROTATION_NAME_MAX} 个字符`;
  }
  if (!ROTATION_NAME_PATTERN.test(name)) {
    return "轴名称只能包含中文、字母、数字、空格、-、_";
  }
  if (ROTATION_RESERVED_NAMES.test(name)) {
    return "该名称是系统保留名，请换一个";
  }
  return "";
}

/** 输入时拦截非法字符与超长输入（中文输入法组合输入不经过此回调） */
function isRotationNameInputAllowed(value) {
  if (value === "") return true;
  return (
    [...value].length <= ROTATION_NAME_MAX && ROTATION_NAME_PATTERN.test(value)
  );
}

/** 校验 + 构建 + 写入轴管理；轴名称就是唯一标识（存储文件名） */
async function saveToManager() {
  const name = rotationName.value.trim();
  const nameError = validateRotationName(name);
  if (nameError) {
    message.warning(nameError);
    return;
  }
  if (rotationName.value !== name) rotationName.value = name;

  const json = buildRotationJson();
  if (json == null) return;

  const currentKey = savedRotationKey.value; // 正在编辑的轴；新建为 null
  const isRename = !!currentKey && currentKey !== name;

  // Windows/macOS 文件名不区分大小写，仅改大小写会让新旧文件互相覆盖
  if (isRename && currentKey.toLowerCase() === name.toLowerCase()) {
    message.warning("暂不支持只修改名称大小写，请换一个名称");
    return;
  }

  // 新建或改名：目标名称已被其他轴占用时处理
  if (!currentKey || isRename) {
    const existing = await findRotationByName(name);
    if (existing && existing.id !== currentKey) {
      const exact = existing.name === name || existing.id === name;
      if (!exact) {
        // 大小写不同的同名轴在 Windows 上会落到同一个文件
        message.warning(
          `已存在轴「${existing.name || existing.id}」，名称仅大小写不同，请换一个`,
        );
        return;
      }
      if (isRename) {
        // 改名不合并：避免把两个轴的内容混在一起
        message.warning(`轴名称「${name}」已被占用，请换一个名称`);
        return;
      }
      dialog.warning({
        title: "覆盖已有轴？",
        content: `轴管理中已存在轴「${existing.name || name}」，继续保存会覆盖它的原有内容。确定覆盖吗？`,
        positiveText: "覆盖",
        negativeText: "取消",
        onPositiveClick: () =>
          persistRotation(name, name, json, {
            overwrite: true,
            // 历史轴的文件名可能与名称不同：写入新文件后清掉旧记录
            removeKey: existing.id !== name ? existing.id : null,
          }),
      });
      return;
    }
  }

  // 改名或历史 slug 文件名：写入名称文件后删除旧记录
  const removeKey = currentKey && currentKey !== name ? currentKey : null;
  await persistRotation(name, name, json, { overwrite: false, removeKey });
}

/** 按名称查重（名称是唯一标识；兼容文件名与名称不一致的历史轴） */
async function findRotationByName(name) {
  try {
    const resp = await fetch("/api/rotations");
    if (!resp.ok) return null;
    const list = await resp.json();
    if (!Array.isArray(list)) return null;
    const lower = name.toLowerCase();
    return (
      // 精确命中优先
      list.find((r) => r && (r.name === name || r.id === name)) ||
      // 再找仅大小写不同的记录，交给调用方决定是否拒绝
      list.find(
        (r) =>
          r &&
          ((r.name && r.name.toLowerCase() === lower) ||
            (r.id && r.id.toLowerCase() === lower)),
      ) ||
      null
    );
  } catch {
    // 查重请求失败不阻断保存，继续以名称为 key 写入
    return null;
  }
}

/** 真正写入轴文件；成功后按需删除旧记录（改名 / 历史文件名迁移） */
async function persistRotation(
  key,
  name,
  json,
  { overwrite = false, removeKey = null } = {},
) {
  try {
    const resp = await fetch("/api/rotations/" + encodeURIComponent(key), {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: json,
    });
    const data = await resp.json().catch(() => ({}));
    if (!resp.ok) {
      message.error("保存失败: " + (data.error || `HTTP ${resp.status}`));
      return;
    }

    savedRotationKey.value = key;

    // 改名后同步 ?load=，避免刷新时仍按旧 key 加载
    if (route.query.load && route.query.load !== key) {
      router.replace({ query: { ...route.query, load: key } });
    }

    if (removeKey && removeKey !== key) {
      const removed = await deleteRotation(removeKey);
      if (!removed) {
        message.warning("新轴已保存，但旧记录删除失败，请到轴管理手动删除");
      }
    }

    const label = data.name || name;
    message.success(
      overwrite ? `已覆盖轴：${label}` : `已保存到轴管理：${label}`,
    );
  } catch (e) {
    message.error("保存失败: 网络错误");
  }
}

/** 删除轴记录（改名 / 历史文件名迁移时清理旧文件） */
async function deleteRotation(key) {
  try {
    const resp = await fetch("/api/rotations/" + encodeURIComponent(key), {
      method: "DELETE",
    });
    return resp.ok;
  } catch {
    return false;
  }
}

function cleanCondition(cond) {
  const result = { ...cond };
  Object.keys(result).forEach((k) => {
    if (result[k] === undefined || result[k] === null) delete result[k];
  });
  return result;
}

function clearAll() {
  dialog.warning({
    title: "清空编辑器",
    content: "确定清空整个编辑器？轴名称、编排、属性要求、选中角色等都会重置。",
    positiveText: "清空",
    negativeText: "取消",
    onPositiveClick: () => {
      // 轴基本信息
      rotationName.value = "";
      rotationAuthor.value = "";
      rotationVersion.value = "2.4";
      rotationData.name = "";
      rotationData.author = "";
      rotationData.gameVersion = "2.4";
      rotationData.createdAt = null;
      rotationData.formation = [];
      rotationData.characterSequences = [];

      // 共鸣效率要求
      Object.keys(statReqMap).forEach((k) => delete statReqMap[k]);

      // 编队（入场键由编队槽位决定，一起清空）
      teamNames.value = [];
      teamDraft.value = [emptyTeamSlot(), emptyTeamSlot(), emptyTeamSlot()];
      teamModal.show = false;

      // 选中动作 / 已保存轴的名称（存储 key）
      selectedAction.value = null;
      savedRotationKey.value = null;

      // 左侧选中角色与图标面板
      selectedCharId.value = null;
      panelAssets.value = [];
      panelState.value = "hint";
      searchQuery.value = "";
      doSearch(true);
    },
  });
}

// 页面加载时先拉一次全量角色列表 + 声骸档案
onMounted(() => {
  doSearch();
  // 全量索引：画布节点只有角色名，切头像/显示皮肤名要反查角色 id
  loadAllCharacters();
  loadEchoes();
  maybeLoadFromQuery();
  // 拖拽中边缘自动滚动：document 级监听，光标不在节点上也能滚页
  document.addEventListener("dragstart", onDocDragStart);
  document.addEventListener("dragover", onEdgeDragOver);
  document.addEventListener("dragend", onDocDragEnd);
  document.addEventListener("drop", onDocDragEnd);
  document.addEventListener("dragleave", onDocDragLeave);
});

onUnmounted(() => {
  document.removeEventListener("dragstart", onDocDragStart);
  document.removeEventListener("dragover", onEdgeDragOver);
  document.removeEventListener("dragend", onDocDragEnd);
  document.removeEventListener("drop", onDocDragEnd);
  document.removeEventListener("dragleave", onDocDragLeave);
  onDocDragEnd();
});

// ── 从轴管理「编辑」跳入：?load=轴名称 ──────────
// 编辑器被 keep-alive 缓存，再次带 load 跳入时组件可能已挂载，靠 watch 兜底
watch(
  () => route.query.load,
  (v) => {
    const key = v == null ? "" : String(v);
    if (key && key !== savedRotationKey.value) loadRotationForEdit(key);
  },
);

async function loadRotationForEdit(id) {
  try {
    const resp = await fetch("/api/rotations/" + encodeURIComponent(id));
    if (!resp.ok) {
      message.error("加载轴失败：不存在或已被删除");
      return;
    }
    const data = await resp.json();
    applyRotationForEdit(data, id);
    message.success(`已加载「${data.name || id}」，可在原基础上编辑`);
  } catch (e) {
    message.error("加载轴失败：网络错误");
  }
}

function maybeLoadFromQuery() {
  const loadId = route.query.load;
  if (loadId) loadRotationForEdit(String(loadId));
}

/** 轴 JSON → 编辑器内部结构，整体覆盖当前编排 */
function applyRotationForEdit(data, id) {
  rotationName.value = data.name || "";
  rotationAuthor.value = data.author || "";
  rotationVersion.value = data.gameVersion || "2.4";

  rotationData.characterSequences = (data.characterSequences || []).map(
    (seq) => ({
      characterName: seq.characterName,
      enterKey: seq.enterKey || "",
      enterMode: seq.enterMode === "INTRO" ? "INTRO" : "NORMAL",
      portrait: seq.portrait || null,
      portraitMask: seq.portraitMask || null,
      enterTrigger: seq.enterTrigger || null,
      actions: (seq.actions || []).map((a) => ({
        ...a,
        // 轴内动作归属该节点角色，禁止跨角色拖动（与新建时的规则一致）
        ownerChar: seq.characterName,
        // 历史字段：原样保留（不再用 name 回填，也不再在 UI 显示/修改）
        skillName: a.skillName ?? null,
        description: a.description ?? null,
        notes: a.notes ?? null,
        icon: resolveActionIcon(a),
        ready: a.ready || null,
        trigger: resolveActionTrigger(a),
        assetFile: null,
        assetMaskFile: null,
        assetStrategy: null,
        assetRegion: null,
        _iconFailed: false,
      })),
    }),
  );

  // 共鸣效率要求
  Object.keys(statReqMap).forEach((k) => delete statReqMap[k]);
  (data.statRequirements || []).forEach((r) => {
    if (r.characterName) {
      statReqMap[r.characterName] = {
        op: r.op || "GTE",
        value: r.value ?? null,
      };
    }
  });

  // 编队 = 轴文件里的 formation（保存时按编队槽位顺序写入，索引 +1 即入场键）。
  // 不再用节点顺序兜底：formation 缺失就是空编队，保存时会被「编队为空」拦下
  const team = (data.formation || [])
    .map((f) => f && f.characterName)
    .filter(Boolean);
  teamNames.value = [...new Set(team)].slice(0, MAX_TEAM_MEMBERS);
  rotationData.characterSequences.forEach((s) => {
    const idx = teamNames.value.indexOf(s.characterName);
    s.enterKey = idx >= 0 ? String(idx + 1) : "";
  });

  selectedAction.value = null;
  // 再保存 = 更新同一轴（轴名称即唯一标识）；createdAt 由后端维护，改名时原样带回
  rotationData.createdAt = data.createdAt || null;
  savedRotationKey.value = id;
}

// 节点增删/移动/加载后，实时重算「连续相同角色」标红
watch(
  () =>
    rotationData.characterSequences.map((s) => s.characterName).join("\u0000"),
  () => {
    invalidSeqIndexes.value = findSeqConflicts().indexes;
  },
);

// 同步「编辑器是否有内容」给轴管理做跳转前检查
watch(
  () => rotationData.characterSequences.length,
  (n) => {
    editorHasContent.value = n > 0;
  },
  { immediate: true },
);
</script>

<style scoped>
/* ─── 两栏布局 ─────────────────────────────── */
.editor-grid {
  display: grid;
  grid-template-columns: 1fr 2fr;
  gap: 18px;
  align-items: stretch;
  font-size: 14px;
  /* 页面锁定一屏：nav 54px + 1px 底边框 + page-wide 上下 padding 12×2 = 79px，
     再留 1px 余量吸收缩放后的亚像素取整，避免页面多出 1px 滚动条 */
  height: calc(100vh - 80px);
  min-height: 520px;
}
.editor-grid > section {
  min-height: 0;
}

/* 左栏：编队 / 技能图标 / 声骸搜索 / 通用动作 作为一个整体 */
.left-col {
  display: flex;
  flex-direction: column;
  min-height: 0;
  /* 只有内容确实超出时，滚动条出现在左栏内部，而不是整页 */
  overflow-y: auto;
  padding-right: 2px;
}
.left-col > .section-card {
  flex: 0 0 auto;
}
.left-col > .section-card:last-child {
  margin-bottom: 0;
}
/* 技能图标、声骸搜索吃掉剩余高度：窗口越高它们越大，内容始终面板内滚动 */
.left-col > .skill-card,
.left-col > .echo-card {
  flex: 1 1 0;
  display: flex;
  flex-direction: column;
}
.left-col > .skill-card {
  min-height: 130px;
}
.left-col > .echo-card {
  min-height: 160px;
}
.left-col > .skill-card > .skill-panel,
.left-col > .echo-card > .echo-panel {
  flex: 1 1 0;
  height: auto;
  min-height: 64px;
}

/* 右栏：画布卡片铺满这一列，不再需要 sticky */
.right-col {
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.right-col > .canvas-card {
  flex: 1 1 auto;
  height: auto;
  min-height: 420px;
  margin-bottom: 0;
  position: static;
  top: auto;
}
@media (max-width: 1100px) {
  .editor-grid {
    grid-template-columns: 1fr;
    /* 窄屏改上下两栏，恢复正常文档流 */
    height: auto;
    min-height: 0;
  }
  .left-col {
    overflow-y: visible;
  }
  .left-col > .skill-card,
  .left-col > .echo-card {
    flex: 0 0 auto;
  }
  /* 窄屏恢复原来的固定面板高度 */
  .left-col > .skill-card > .skill-panel {
    flex: 0 0 auto;
    height: 180px;
  }
  .left-col > .echo-card > .echo-panel {
    flex: 0 0 auto;
    height: 260px;
  }
  .right-col > .canvas-card {
    min-height: 420px;
  }
}

/* ─── 功能块大卡片（标题 + 内容一体） ─────── */
.section-card {
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid var(--wv-border);
  border-radius: 10px;
  padding: 14px 16px 16px;
  margin-bottom: 14px;
}
/* 标题行：左侧面板标题 + 右侧「可拖动」提示 */
.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 10px;
}
.panel-head .panel-title {
  margin-bottom: 0;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
/* 标题旁的识别类型小标记：识图 / 延时 */
.panel-title.type-title {
  display: flex;
  align-items: center;
  gap: 6px;
  line-height: 1.4;
}
.type-title-text {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.type-badge {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  padding: 1px 6px;
  border-radius: 999px;
  font-size: 11px;
  line-height: 1;
  letter-spacing: 0;
  white-space: nowrap;
  user-select: none;
}
.type-badge.vision {
  color: #7fd1ff;
  background: rgba(64, 158, 255, 0.16);
  border: 1px solid rgba(64, 158, 255, 0.35);
}
.type-badge.delay {
  color: #ffc46b;
  background: rgba(255, 170, 0, 0.14);
  border: 1px solid rgba(255, 170, 0, 0.32);
}
.drag-tip {
  flex: 0 0 auto;
  padding: 2px 8px;
  border: 1px dashed rgba(255, 255, 255, 0.18);
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.04);
  color: #8a8fa3;
  font-size: 12px;
  line-height: 1.3;
  white-space: nowrap;
  user-select: none;
  cursor: help;
}
/* 卡片内不再套边框，避免双重描边 */
.section-card .panel-box {
  border: none;
  background: transparent;
  padding: 0;
  min-height: 0;
}
/* 画布空状态仍要虚线落点提示；占满画布，轴编排卡片定高后空画布更自然 */
#seqCanvas > .drop-hint {
  border: 2px dashed #333;
  border-radius: 8px;
  min-height: 120px;
  height: 100%;
  box-sizing: border-box;
  display: flex;
  align-items: center;
  justify-content: center;
}

/* ─── 轴编排卡片：高度由右栏 flex 分配，画布区独立滚动 ─── */
.canvas-card {
  display: flex;
  flex-direction: column;
  min-height: 420px;
  /* 高度不再写死：右栏铺满一屏，卡片随栏高伸缩，加节点只让画布内部滚动 */
}
.canvas-card .head-row,
.canvas-card .meta-row {
  flex: 0 0 auto;
}
/* 动作详情固定在画布卡片底部：占固定高度、内部滚动，不随节点数量浮层遮挡 */
.canvas-card .action-detail {
  flex: 0 0 auto;
  margin-top: 10px;
  padding-top: 8px;
  border-top: 1px solid rgba(255, 255, 255, 0.08);
}
.canvas-card .action-detail .panel-title {
  font-size: 14px;
  margin-bottom: 6px;
}
.canvas-card .action-detail .action-info {
  height: 190px;
  overflow-y: auto;
  padding: 6px 10px;
  margin-top: 0;
}
.canvas-card .action-detail .action-info .info-row {
  padding: 3px 0;
}
.canvas-card .action-detail .action-info > .drop-hint {
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0 12px;
  box-sizing: border-box;
}
#seqCanvas {
  flex: 1 1 auto;
  min-height: 120px;
  overflow-y: auto;
  padding-right: 4px;
  /* 拖拽经过时浏览器的滚动高亮/惯性不干扰插入指示 */
  overscroll-behavior: contain;
}
/* 编队卡拖到画布空白处：整块画布虚线高亮，提示可落到末尾 */
#seqCanvas.canvas-drop-active {
  border: 2px dashed rgba(0, 200, 180, 0.55);
  border-radius: 8px;
  background: rgba(0, 200, 180, 0.06);
  box-shadow: inset 0 0 0 1px rgba(0, 200, 180, 0.15);
}

/* ─── 拖拽边缘滚动提示条 ───────────────────── */
.edge-hint {
  position: fixed;
  left: 0;
  right: 0;
  height: 38px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  font-size: 13px;
  letter-spacing: 0.05em;
  color: rgba(255, 255, 255, 0.7);
  background: rgba(0, 200, 180, 0.1);
  border: 1px dashed rgba(0, 200, 180, 0.45);
  opacity: 0;
  transition:
    opacity 0.18s ease,
    background 0.18s ease,
    color 0.18s ease;
  pointer-events: none; /* 不拦截拖拽事件，命中其下方的真实元素 */
  z-index: 30;
}
.edge-hint.on {
  opacity: 1;
}
.edge-hint.act {
  color: #fff;
  background: rgba(0, 200, 180, 0.28);
  border-color: var(--wv-primary);
  font-weight: 600;
}
.edge-hint-top {
  top: 0;
  border-top: none;
  border-left: none;
  border-right: none;
  border-radius: 0 0 10px 10px;
}
.edge-hint-bottom {
  bottom: 0;
  border-bottom: none;
  border-left: none;
  border-right: none;
  border-radius: 10px 10px 0 0;
}
.edge-hint.act .edge-hint-arrow {
  animation: edge-hint-bounce 0.5s ease-in-out infinite alternate;
}
.edge-hint-top.act .edge-hint-arrow {
  animation-name: edge-hint-bounce-up;
}
.edge-hint-bottom.act .edge-hint-arrow {
  animation-name: edge-hint-bounce-down;
}
@keyframes edge-hint-bounce-up {
  from {
    transform: translateY(0);
  }
  to {
    transform: translateY(-5px);
  }
}
@keyframes edge-hint-bounce-down {
  from {
    transform: translateY(0);
  }
  to {
    transform: translateY(5px);
  }
}

/* ─── 面板小标题 ───────────────────────────── */
.panel-title {
  font-size: 14px;
  color: #999;
  letter-spacing: 0.06em;
  margin-bottom: 8px;
}
/* 标题 + 角色数标记（如 2 / 3） */
.head-title {
  display: flex;
  align-items: center;
  gap: 8px;
}
.head-title .panel-title {
  margin-bottom: 0;
}

/* ─── 通用面板框（原 bootstrap border rounded） ── */
.panel-box {
  border: 1px solid var(--wv-border);
  border-radius: 8px;
  padding: 8px;
  min-height: 120px;
}

/* ─── 轴信息输入行 ─────────────────────────── */
.meta-row {
  display: grid;
  grid-template-columns: minmax(0, 4fr) minmax(0, 3fr) minmax(0, 3fr) auto;
  gap: 8px;
  align-items: center;
}
/* 保存 / 清空并排放在输入行右侧 */
.meta-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
/* 轴名称规则提示：独占一行，不挤压输入框 */
.meta-hint {
  grid-column: 1 / -1;
  font-size: 12px;
  line-height: 1.4;
  color: #888;
}

/* ─── 编队卡 / 编辑编队弹框 ─────────────────── */
.team-panel {
  min-height: 96px;
  max-height: 290px;
  overflow-y: auto;
}
.team-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 8px;
  border: 1px solid transparent;
  border-radius: 8px;
  cursor: pointer;
  transition:
    background 0.15s ease,
    border-color 0.15s ease;
}
.team-row + .team-row {
  margin-top: 4px;
}
.team-row:hover {
  background: rgba(255, 255, 255, 0.05);
}
.team-row.selected {
  background: rgba(0, 200, 180, 0.1);
  border-color: rgba(0, 200, 180, 0.5);
}
.team-row img {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  object-fit: cover;
  background: #1a1a2e;
  flex: none;
}
.team-row-info {
  flex: 1 1 auto;
  min-width: 0;
}
.team-row-name {
  font-size: 14px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.team-row-sub {
  font-size: 12px;
  color: #8a8fa3;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.team-row-actions {
  display: flex;
  gap: 4px;
  flex: none;
}
.team-slot-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  border-radius: 6px;
  font-size: 12px;
  font-weight: 700;
  color: var(--wv-primary);
  background: rgba(0, 200, 180, 0.12);
  border: 1px solid rgba(0, 200, 180, 0.4);
  flex: none;
}
.team-edit-btn {
  margin-top: 8px;
}

/* 编辑编队弹框：左侧搜索列表，右侧 3 个槽位 */
.team-modal-body {
  display: grid;
  grid-template-columns: 1.05fr 1fr;
  gap: 16px;
  align-items: start;
}
.team-modal-search {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.team-modal-char-list,
.char-panel.team-modal-char-list {
  height: 360px;
  margin-top: 0;
}
.team-modal-char-list .char-search-result {
  cursor: pointer;
}
.team-modal-tip {
  font-size: 12px;
  line-height: 1.5;
  color: #8a8fa3;
}
.team-slots {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.team-slots-note {
  font-size: 12px;
  line-height: 1.5;
  color: #8a8fa3;
}
.team-slot-row {
  border: 1px solid var(--wv-border);
  border-radius: 8px;
  padding: 8px 10px;
}
.team-slot-row.empty {
  border-style: dashed;
  opacity: 0.7;
}
.team-slot-head {
  display: flex;
  align-items: center;
  gap: 8px;
}
.team-slot-head img,
.team-slot-empty-avatar {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  object-fit: cover;
  background: #1a1a2e;
  flex: none;
}
.team-slot-empty-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #666;
}
.team-slot-name {
  flex: 1 1 auto;
  min-width: 0;
  font-size: 14px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.team-slot-tools {
  display: flex;
  gap: 2px;
  flex: none;
}
.team-slot-stat {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 8px;
  padding-left: 28px;
}
.team-modal-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  font-size: 12px;
}
.team-modal-btns {
  display: flex;
  gap: 8px;
  /* 左侧「请填写 0~300」提示消失后，按钮仍贴右，不会因为 flex 布局跳到左边 */
  margin-left: auto;
}

/* ─── 左栏：可拖图标 ───────────────────────── */
.char-panel {
  /* 固定高度：每行 58px，290px 正好排 5 行（不留半行）。第 6 行起在面板内滚动，
     高度不随搜索结果增减变化，下面的卡片不会被挤下去 */
  height: 290px;
  overflow-y: auto;
  margin-top: 8px;
  /* 滚动条样式与「声骸搜索」一致：直接用 app.css 里的全局细滚动条，
     不要再加 scrollbar-width / scrollbar-gutter，Chrome 会改用原生滚动条 */
}
/* 技能图标面板：固定 2 行高度，图标再多也在面板内部滚动 */
.skill-panel {
  height: 180px;
  overflow-y: auto;
}
.asset-icon {
  /* 方图按比例撑满 .asset-item 的宽度：不写死宽高，缩放 / 改字号都跟着走 */
  width: 100%;
  height: auto;
  aspect-ratio: 1 / 1;
  box-sizing: border-box;
  border-radius: 8px;
  cursor: grab;
  border: 2px solid transparent;
  object-fit: cover;
  background: #1a1a2e;
}
.asset-icon:hover {
  border-color: var(--wv-primary);
  transform: scale(1.1);
}
.asset-icon:active {
  cursor: grabbing;
}
.asset-item {
  /* 固定宽度：3.45rem ≈ 55.2px（根字号 16px 基准）。用 rem 让它在页面缩放 /
    根字号变化时等比跟着放大缩小，而不是写死像素 */
  --asset-item-w: 3.45rem;
  width: var(--asset-item-w);
  flex: 0 0 auto;
  display: inline-flex;
  flex-direction: column;
  align-items: center;
  margin: 4px;
}
.asset-item .label {
  font-size: 12px;
  color: #aaa;
  margin-top: 3px;
  max-width: 100%;
  text-align: center;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.special-action {
  display: inline-flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 3px;
  width: 72px;
  height: 60px;
  border-radius: 8px;
  cursor: grab;
  font-size: 10px;
  font-weight: bold;
  color: #fff;
}
.special-action .sa-icon {
  width: 32px;
  height: 32px;
  object-fit: contain;
  pointer-events: none;
}
.special-action > span {
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.special-action.atk {
  background: linear-gradient(135deg, #6c757d, #495057);
}
.special-action.heavy {
  background: linear-gradient(135deg, #fd7e14, #d63384);
}
.special-action.jump {
  background: linear-gradient(135deg, #20c997, #0d6efd);
}
.special-action.echo {
  background: linear-gradient(135deg, #0d6efd, #6610f2);
}
.special-action.custom {
  background: linear-gradient(135deg, #6741d9, #c2255c);
}

.char-search-result {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px;
  border-radius: 8px;
  cursor: pointer;
  transition: background 0.15s;
  border: 1px solid transparent;
}
.char-search-result:hover {
  background: rgba(0, 200, 180, 0.1);
}
.char-search-result.selected {
  background: rgba(0, 200, 180, 0.15);
  border-color: var(--wv-primary);
}
.char-search-result img {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  object-fit: cover;
  flex: 0 0 auto;
}
.char-search-info {
  flex: 1 1 auto;
  min-width: 0; /* 允许子项省略号收缩 */
}
.char-search-name,
.char-search-sub {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.char-search-name {
  font-size: 15px;
  font-weight: bold;
}
.char-search-sub {
  font-size: 12px;
  color: #888;
}
/* 角色行右侧的「＋ 添加」：不随名字挤压，禁用时降低存在感 */
.char-add-cell {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: flex-end;
}
.char-add-cell .n-button {
  font-size: 12px;
  padding: 0 10px;
  border-radius: 999px;
  white-space: nowrap;
  transition:
    transform 0.15s ease,
    box-shadow 0.15s ease;
}
.char-add-cell .n-button:not(:disabled):hover {
  transform: translateY(-1px);
  box-shadow: 0 3px 10px rgba(0, 200, 180, 0.28);
}
.char-add-cell .n-button:not(:disabled):active {
  transform: translateY(0);
  box-shadow: none;
}
.char-add-cell .n-button:disabled {
  opacity: 0.45;
  /* 禁用时点击穿透到整行：悬浮提示仍可显示，也还能点选该角色 */
  pointer-events: none;
}

/* 角色行右侧操作区：切换头像 + 添加并排，不挤压名字 */
.char-actions {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 6px;
}
.portrait-switch-btn.n-button {
  font-size: 11px;
  padding: 0 8px;
  border-radius: 999px;
  white-space: nowrap;
  border: 1px solid rgba(0, 200, 180, 0.4);
  color: var(--wv-primary);
}
.portrait-switch-btn.n-button:hover {
  border-color: var(--wv-primary);
  background: rgba(0, 200, 180, 0.1);
}

/* ─── 中栏：编排画布 ───────────────────────── */
.seq-node {
  border: 1px solid #444;
  border-radius: 12px;
  padding: 12px;
  margin-bottom: 12px;
  background: #1a1a2e;
  /* 拖动排序的插入线 / 拦截提示的定位基准 */
  position: relative;
}
/* 连续相同角色：删除时提醒、保存时标红，方便定位问题节点 */
.seq-node.seq-node-invalid {
  border-color: #e05252;
  box-shadow: 0 0 0 2px rgba(224, 82, 82, 0.25);
}
/* ─── 角色卡片整卡拖动排序 ─────────────────── */
/* 拖动中的卡片淡出，暗示它正在被移动 */
.seq-node.node-dragging {
  opacity: 0.45;
}
/* 悬停落点：描边高亮，配合插入线指示会插到哪里 */
.seq-node.node-drop-hover {
  border-color: rgba(0, 200, 180, 0.5);
}
/* 插入线：落在卡片上缘 = 插到它前面，下缘 = 插到末尾 */
.seq-node.node-drop-top::before,
.seq-node.node-drop-bottom::before {
  content: "";
  position: absolute;
  left: 10px;
  right: 10px;
  height: 3px;
  border-radius: 2px;
  background: var(--wv-primary);
  box-shadow: 0 0 8px rgba(0, 200, 180, 0.65);
  pointer-events: none;
  z-index: 5;
}
.seq-node.node-drop-top::before {
  top: -8px;
}
.seq-node.node-drop-bottom::before {
  bottom: -8px;
}
/* 非法落点：插入线变红，卡片底部给出原因（内容取自 data-drop-hint） */
.seq-node.node-drop-blocked::before {
  background: #e05252;
  box-shadow: 0 0 8px rgba(224, 82, 82, 0.65);
}
.seq-node.node-drop-warn {
  border-color: rgba(224, 82, 82, 0.6);
}
.seq-node.node-drop-warn::after {
  content: attr(data-drop-hint);
  position: absolute;
  left: 10px;
  right: 10px;
  bottom: 8px;
  z-index: 6;
  padding: 6px 10px;
  border: 1px solid rgba(224, 82, 82, 0.55);
  border-radius: 8px;
  background: rgba(35, 14, 14, 0.94);
  color: #ff9a9a;
  font-size: 12px;
  line-height: 1.4;
  text-align: center;
  pointer-events: none;
}
/* 拖动手柄：6 点网格，提示这张卡片可以整卡拖动 */
.node-grip {
  flex: none;
  width: 10px;
  height: 16px;
  background-image: radial-gradient(circle, #8a8fa3 1.1px, transparent 1.4px);
  background-size: 5px 5px;
  opacity: 0.75;
  cursor: grab;
}
.seq-node .node-header {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 10px;
  cursor: grab;
}
.seq-node .node-header img {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  object-fit: cover;
}
.seq-node .node-header .name {
  font-weight: bold;
  font-size: 16px;
}
/* 头像 + 名字整体可点：等同在「搜索角色」里点这一行，快速把技能图标面板切过去 */
.seq-node .node-char {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 3px 10px 3px 3px;
  border-radius: 8px;
  cursor: pointer;
  transition: background-color 0.15s;
}
.seq-node .node-char:hover {
  background: rgba(255, 255, 255, 0.08);
}
/* 轴序列号：节点顺序徽标，替代默认 tag 的灰底样式 */
.seq-node .seq-index {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
  min-width: 34px;
  height: 30px;
  padding: 0 9px;
  border: 1px solid rgba(0, 200, 180, 0.45);
  border-radius: 8px;
  background: linear-gradient(
    180deg,
    rgba(0, 200, 180, 0.18),
    rgba(0, 200, 180, 0.06)
  );
  box-shadow: 0 0 0 1px rgba(0, 0, 0, 0.25) inset;
  color: var(--wv-primary);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 15px;
  font-weight: 700;
  line-height: 1;
  letter-spacing: 0.02em;
}
.seq-node .seq-index-hash {
  margin-right: 1px;
  font-weight: 600;
  opacity: 0.65;
}
/* 入场键：只读展示（数值由队伍顺序自动生成），虚线边 + 问号光标提示不可编辑 */
.seq-node .enter-key-chip {
  display: inline-flex;
  align-items: center;
  flex: none;
  height: 28px;
  padding: 0 10px;
  border: 1px dashed #5a5a6e;
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.04);
  color: #b9b9c6;
  font-size: 12px;
  line-height: 1;
  white-space: nowrap;
  cursor: help;
}
.portrait-placeholder {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  background: #333;
  display: flex;
  align-items: center;
  justify-content: center;
}
.grow-end {
  margin-left: auto;
}

.action-slots {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  min-height: 56px;
  padding: 8px;
  border-radius: 8px;
  border: 2px dashed #333;
  transition: border-color 0.2s;
}
.action-slots.drag-over {
  border-color: var(--wv-primary);
  background: rgba(0, 200, 180, 0.08);
}
/* 图标归属角色不匹配：红色边框 + 覆盖层提示 */
.action-slots.drag-blocked {
  position: relative;
  border-color: #e05252;
  background: rgba(224, 82, 82, 0.1);
}
.action-slots.drag-blocked::after {
  content: attr(data-blocked-hint);
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 4px 8px;
  font-size: 13px;
  color: #ff9a9a;
  background: rgba(35, 14, 14, 0.9);
  border-radius: 6px;
  text-align: center;
  pointer-events: none;
  z-index: 3;
}
.action-slot {
  display: inline-flex;
  flex-direction: column;
  align-items: center;
  padding: 4px 8px;
  border-radius: 8px;
  background: #16213e;
  border: 1px solid #333;
  cursor: grab;
  position: relative;
  min-width: 64px;
}
.action-slot:hover {
  border-color: #555;
}
.action-slot.selected {
  border-color: var(--wv-primary);
  box-shadow: 0 0 0 2px rgba(0, 200, 180, 0.35);
  background: #16304a;
}
.action-slot .slot-icon {
  width: 40px;
  height: 40px;
  border-radius: 6px;
  object-fit: cover;
}
.action-slot .slot-icon.placeholder {
  display: flex;
  align-items: center;
  justify-content: center;
  background: #222;
  color: #666;
  font-size: 22px;
}
.action-slot .slot-label {
  font-size: 12px;
  color: #aaa;
  margin-top: 3px;
}
.action-slot .slot-key {
  font-size: 11px;
  color: var(--wv-primary);
}
.action-slot .remove-btn {
  position: absolute;
  top: -6px;
  right: -6px;
  width: 18px;
  height: 18px;
  border-radius: 50%;
  background: #dc3545;
  color: #fff;
  border: none;
  font-size: 12px;
  line-height: 18px;
  text-align: center;
  cursor: pointer;
  display: none;
}
.action-slot:hover .remove-btn {
  display: block;
}
/* 拖动排序：插入位置指示线 */
.action-slot.insert-before::before,
.action-slot.insert-after::after {
  content: "";
  position: absolute;
  top: -2px;
  bottom: -2px;
  width: 3px;
  background: var(--wv-primary);
  border-radius: 2px;
}
.action-slot.insert-before::before {
  left: -7px;
}
.action-slot.insert-after::after {
  right: -7px;
}
.action-slot.dragging {
  opacity: 0.4;
  cursor: grabbing;
}

/* ─── 选中动作详情 ─────────────────────────── */
.action-info {
  min-height: 0;
  padding: 10px 12px;
}
.action-info .info-row {
  display: flex;
  align-items: baseline;
  gap: 10px;
  padding: 5px 0;
  font-size: 14px;
}
.action-info .info-row + .info-row {
  border-top: 1px dashed #2a2a2a;
}
.action-info .info-label {
  flex: 0 0 48px;
  color: #888;
  font-size: 13px;
}
.action-info .info-value {
  color: #ddd;
  word-break: break-all;
}
.action-info .info-value.strong {
  color: #fff;
  font-weight: 600;
}
.action-info .info-row.name-row {
  align-items: flex-start;
}
.action-info .name-edit {
  flex: 1 1 auto;
  min-width: 0;
}
.action-info .info-row.text-row {
  align-items: flex-start;
}
.action-info .compact-row {
  align-items: center;
  gap: 8px 22px;
  /* 窄屏时整格换行，而不是把「延迟」里的 ms 挤到数字框下面 */
  flex-wrap: wrap;
}
.action-info .info-cell {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.action-info .info-cell .info-label {
  flex: 0 0 auto;
}
.action-info .text-row .info-label {
  padding-top: 4px;
}
.action-info .text-edit {
  flex: 1 1 auto;
  min-width: 0;
}
.action-info .name-hint {
  display: block;
  margin-top: 4px;
  color: #666;
  font-size: 12px;
  font-weight: 400;
}
.action-info .info-value.key {
  color: var(--wv-primary);
  font-family: Consolas, monospace;
}
/* 按键：与「说明」「备注」对齐——标签固定 48px + 10px 间距。
   不可编辑的类型也套同尺寸静态框，切换角色时整行不会跳动 */
.action-info .info-cell.key-cell {
  flex: 0 0 auto;
  gap: 10px;
}
.action-info .info-cell.key-cell .info-label {
  flex: 0 0 48px;
}
.action-info .key-edit {
  flex: 0 0 auto;
  width: 92px;
  /* Consolas 没有中文字形，中文会被浏览器丢给系统等宽字体（Windows 下是宋体），
     和上面的雅黑差异明显；这里显式让中文回落到面板同款字体 */
  font-family: Consolas, "Microsoft YaHei", "PingFang SC", sans-serif;
}
/* 按键说明：常驻一行，讲清 key 只影响提示文字、不参与识别与推进 */
.action-info .info-row.key-hint-row {
  align-items: flex-start;
  gap: 8px;
  padding: 0 0 4px;
  border-top: none;
}
.action-info .key-hint {
  flex: 1 1 auto;
  min-width: 0;
  color: #777;
  font-size: 11px;
  line-height: 1.5;
}
.action-info .key-hint-row .n-button {
  flex: 0 0 auto;
}
/* 延迟：数字框与 ms 强制同一行，不被挤压换行 */
.action-info .delay-value {
  display: inline-flex;
  align-items: center;
  flex: 0 0 auto;
  flex-wrap: nowrap;
  gap: 6px;
  white-space: nowrap;
}
.action-info .delay-value .delay-input {
  flex: 0 0 auto;
}
.action-info .info-value .delay-unit {
  margin-left: 0;
  color: #888;
  font-size: 12px;
}

.drop-hint {
  text-align: center;
  color: #666;
  padding: 20px;
  font-size: 14px;
}

.echo-panel {
  /* 固定高度：搜索声骸时匹配数量变化不再改变卡片高度 */
  height: 220px;
  overflow-y: auto;
  margin-top: 8px;
}

/* 固定高度面板里的空状态：占满面板并垂直居中，不要贴在顶部 */
.char-panel > .drop-hint,
.skill-panel > .drop-hint,
.echo-panel > .drop-hint {
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  box-sizing: border-box;
  padding: 0 12px;
}

/* ─── 轴编排标题行 ─────────────────────────── */
.canvas-card .head-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

/* ─── 头像 / 皮肤切换弹窗 ─────────────────── */
.portrait-modal-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
  max-height: 56vh;
  overflow-y: auto;
  padding-right: 4px;
}
.portrait-row {
  border: 1px solid var(--wv-border);
  border-radius: 10px;
  padding: 10px 12px;
  background: rgba(255, 255, 255, 0.02);
}
.portrait-row-head {
  display: flex;
  align-items: center;
  gap: 10px;
}
.portrait-row-avatar {
  width: 36px;
  height: 36px;
  flex: 0 0 auto;
  border-radius: 50%;
  object-fit: cover;
  background: #2a2a40;
}
.portrait-row-avatar-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  color: #666;
}
.portrait-row-info {
  min-width: 0;
}
.portrait-row-name {
  font-size: 15px;
  font-weight: bold;
}
.portrait-row-sub {
  font-size: 12px;
  color: #888;
}
.portrait-options {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 10px;
}
.portrait-option {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  width: 78px;
  padding: 6px 4px;
  border: 2px solid transparent;
  border-radius: 10px;
  background: #22223a;
  color: inherit;
  font: inherit;
  cursor: pointer;
  transition:
    border-color 0.15s ease,
    transform 0.15s ease,
    box-shadow 0.15s ease;
}
.portrait-option:hover {
  border-color: rgba(0, 200, 180, 0.45);
  transform: translateY(-1px);
}
.portrait-option.active {
  border-color: var(--wv-primary);
  box-shadow: 0 0 0 2px rgba(0, 200, 180, 0.18);
}
.portrait-option img {
  width: 52px;
  height: 52px;
  border-radius: 50%;
  object-fit: cover;
  background: #2a2a40;
}
.portrait-option-name {
  max-width: 100%;
  font-size: 11px;
  line-height: 1.3;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.portrait-option-check {
  position: absolute;
  top: 2px;
  right: 5px;
  color: var(--wv-primary);
  font-size: 12px;
  font-weight: bold;
}
.portrait-row-warn {
  margin-top: 8px;
  font-size: 12px;
  line-height: 1.4;
  color: #e0a252;
}
.portrait-modal-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.portrait-modal-btns {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-left: auto;
}
</style>
