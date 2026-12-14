<script setup lang="ts">
import Drawer from './Drawer.vue';

defineProps<{
  modelValue: boolean;
}>();

const emit = defineEmits<{
  'update:modelValue': [value: boolean];
}>();

const argElements = [
  { code: 'SF', name: '个别事实判断', tone: 'sf', note: '针对本案具体事实的认定或陈述' },
  { code: 'GF', name: '一般事实判断', tone: 'gf', note: '经验法则、交易习惯或一般事实规律' },
  { code: 'SM', name: '实质理由', tone: 'sm', note: '针对本案法律评价的实质理由；合同解释归 SM-C' },
  { code: 'SM-C', name: '合同及合同解释', tone: 'sm', note: 'v1.2 归入 SM 子类，不归 GM-C' },
  { code: 'GM', name: '形式理由', tone: 'gm', note: '一般规范的运用，必须选择二级子类' },
  { code: 'GM-L', name: '法律条文', tone: 'gm', note: '法律、司法解释的直接引用或完全转述' },
  { code: 'GM-I', name: '法律解释', tone: 'gm', note: '对法条的解释变动或学理规范判断' },
  { code: 'GM-U', name: '习惯与行业惯例', tone: 'gm' },
  { code: 'GM-M', name: '道德与价值观念', tone: 'gm' },
  { code: 'GM-O', name: '其他', tone: 'gm' },
];

const nonArgElements = [
  { code: 'IS', name: '争议焦点', tone: 'is' },
  { code: 'AS', name: '主张', tone: 'non' },
  { code: 'SS', name: '支持性陈述', tone: 'non' },
  { code: 'JG', name: '裁判结论', tone: 'non' },
  { code: 'JD', name: '裁判理由说明', tone: 'non' },
  { code: 'Non-O', name: '其他非论证单元', tone: 'non' },
];

const relations = [
  { code: 'S', name: '支持', glyph: 'solid', desc: '前提支持结论（实心圆 + 有向边）' },
  { code: 'A', name: '反对', glyph: 'hollow', desc: '反驳或削弱目标主张（空心圆 + 有向边）' },
  { code: 'J', name: '组合', glyph: 'plus-j', desc: '多个前提共同联合支持（加号圆）' },
  { code: 'M', name: '匹配', glyph: 'plus-m', desc: '一般规范与具体事实涵摄匹配（加号圆）' },
  { code: 'I', name: '同一', glyph: 'slash', desc: '若干命题表达同一主张（框内斜杠集合）' },
];
</script>

<template>
  <Drawer
    :model-value="modelValue"
    title="标注规范速查（指南 v1.2）"
    subtitle="以正式 v1.2 修订版为准 · 非论证要素不参与关系端点"
    width="440px"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <section class="guide-section">
      <h3>一、文本切分核心规则</h3>
      <ul class="guide-rules">
        <li>首次切分以<strong>句号、分号</strong>为基本边界，内部再按逗号考察子句。</li>
        <li>双引号与书名号内容以配对符号为保护边界，引号栈非空时禁止截断。</li>
        <li>切分支持合并、拆分与连续 20 步撤销，统一文本经裁定确认后进入结构化标注。</li>
      </ul>
    </section>

    <section class="guide-section">
      <h3>二、论证要素（可作关系端点）</h3>
      <ul class="tag-list">
        <li v-for="item in argElements" :key="item.code" class="tag-row">
          <span class="tag-pill" :class="`tag-pill--${item.tone}`">{{ item.code }}</span>
          <div>
            <strong>{{ item.name }}</strong>
            <p>{{ item.note }}</p>
          </div>
        </li>
      </ul>
    </section>

    <section class="guide-section">
      <h3>三、非论证要素（v1.2 六类代码）</h3>
      <div class="non-grid">
        <div v-for="item in nonArgElements" :key="item.code" class="non-item">
          <span class="tag-pill" :class="`tag-pill--${item.tone}`">{{ item.code }}</span>
          <span>{{ item.name }}</span>
        </div>
      </div>
    </section>

    <section class="guide-section">
      <h3>四、五类论证关系与固定图元</h3>
      <ul class="rel-list">
        <li v-for="rel in relations" :key="rel.code" class="rel-row">
          <svg class="rel-glyph" viewBox="0 0 28 28" aria-hidden="true">
            <circle
              v-if="rel.glyph === 'solid'"
              cx="14"
              cy="14"
              r="8"
              fill="var(--rel-s)"
            />
            <circle
              v-else-if="rel.glyph === 'hollow'"
              cx="14"
              cy="14"
              r="8"
              fill="var(--surface-solid)"
              stroke="var(--rel-a)"
              stroke-width="2.5"
            />
            <g v-else-if="rel.glyph === 'plus-j'">
              <circle cx="14" cy="14" r="9" fill="var(--surface-solid)" stroke="var(--rel-j)" stroke-width="2" />
              <path d="M14 9v10M9 14h10" stroke="var(--rel-j)" stroke-width="2" stroke-linecap="round" />
            </g>
            <g v-else-if="rel.glyph === 'plus-m'">
              <circle cx="14" cy="14" r="9" fill="var(--surface-solid)" stroke="var(--rel-m)" stroke-width="2" stroke-dasharray="3 2" />
              <path d="M14 9v10M9 14h10" stroke="var(--rel-m)" stroke-width="2" stroke-linecap="round" />
            </g>
            <g v-else>
              <rect x="5" y="6" width="18" height="16" rx="3" fill="var(--surface-solid)" stroke="var(--rel-i)" stroke-width="2" />
              <path d="M9 19L19 9" stroke="var(--rel-i)" stroke-width="2" stroke-linecap="round" />
            </g>
          </svg>
          <div>
            <strong>{{ rel.code }} · {{ rel.name }}</strong>
            <p>{{ rel.desc }}</p>
          </div>
        </li>
      </ul>
    </section>
  </Drawer>
</template>

<style scoped>
.guide-section + .guide-section {
  margin-top: var(--space-5);
  padding-top: var(--space-4);
  border-top: 1px solid var(--border-subtle);
}

.guide-section h3 {
  margin: 0 0 var(--space-3);
  font-size: var(--text-sm);
  font-weight: 600;
  color: var(--brand-900);
}

.guide-rules {
  margin: 0;
  padding-left: 18px;
  display: grid;
  gap: 6px;
  font-size: var(--text-xs);
  color: var(--text-secondary);
}

.tag-list,
.rel-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: grid;
  gap: var(--space-2);
}

.tag-row,
.rel-row {
  display: grid;
  grid-template-columns: 64px 1fr;
  align-items: start;
  gap: var(--space-3);
  padding: var(--space-2);
  border-radius: var(--radius-md);
  background: var(--surface-glass-subtle);
  border: 1px solid var(--border-subtle);
}

.rel-row {
  grid-template-columns: 32px 1fr;
  align-items: center;
}

.tag-row strong,
.rel-row strong {
  display: block;
  font-size: var(--text-xs);
  color: var(--text-primary);
}

.tag-row p,
.rel-row p {
  margin: 2px 0 0;
  font-size: var(--text-xs);
  color: var(--text-muted);
  line-height: 1.5;
}

.tag-pill {
  display: inline-flex;
  justify-content: center;
  align-items: center;
  padding: 2px 8px;
  border-radius: var(--radius-pill);
  border: 1px solid transparent;
  font-family: var(--font-mono);
  font-size: 11px;
  font-weight: 600;
}

.tag-pill--sf {
  background: var(--tag-sf-bg);
  color: var(--tag-sf-fg);
  border-color: var(--tag-sf-border);
}

.tag-pill--gf {
  background: var(--tag-gf-bg);
  color: var(--tag-gf-fg);
  border-color: var(--tag-gf-border);
}

.tag-pill--sm {
  background: var(--tag-sm-bg);
  color: var(--tag-sm-fg);
  border-color: var(--tag-sm-border);
}

.tag-pill--gm {
  background: var(--tag-gm-bg);
  color: var(--tag-gm-fg);
  border-color: var(--tag-gm-border);
}

.tag-pill--is {
  background: var(--tag-is-bg);
  color: var(--tag-is-fg);
  border-color: var(--tag-is-border);
}

.tag-pill--non {
  background: var(--tag-non-bg);
  color: var(--tag-non-fg);
  border-color: var(--tag-non-border);
}

.non-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-2);
}

.non-item {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: 6px 8px;
  border-radius: var(--radius-md);
  background: var(--surface-glass-subtle);
  border: 1px solid var(--border-subtle);
  font-size: var(--text-xs);
  color: var(--text-secondary);
}

.rel-glyph {
  width: 28px;
  height: 28px;
}
</style>
