<template>
  <div class="page-container">
    <!-- 顶部：项目选择 -->
    <el-card shadow="never" class="page-card">
      <el-form :inline="true" @submit.prevent>
        <el-form-item label="项目">
          <el-select v-model="projectId" placeholder="请选择项目" filterable style="width: 260px" @change="loadAll">
            <el-option v-for="p in projects" :key="p.projectId" :label="`${p.projectKey} · ${p.name}`" :value="p.projectId" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="projectId" label="趋势/累计流">
          <el-date-picker
            v-model="dateRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            start-placeholder="开始"
            end-placeholder="结束"
            style="width: 260px"
            @change="loadDashboardAndCumulative"
          />
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 仪表盘：总量卡片 + 四图 -->
    <el-row :gutter="12" style="margin-top: 16px">
      <el-col :span="6" v-for="c in statCards" :key="c.label">
        <el-card shadow="never" class="page-card" style="text-align: center">
          <div style="font-size: 13px; color: #909399">{{ c.label }}</div>
          <div style="font-size: 24px; font-weight: 600; margin-top: 6px" :style="{ color: c.color }">{{ c.value }}</div>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="12" style="margin-top: 16px">
      <el-col :xs="24" :lg="8">
        <el-card shadow="never" class="page-card">
          <div class="panel-title">状态分布</div>
          <div ref="categoryRef" class="chart" />
        </el-card>
      </el-col>
      <el-col :xs="24" :lg="8">
        <el-card shadow="never" class="page-card">
          <div class="panel-title">经办人分布</div>
          <div ref="assigneeRef" class="chart" />
        </el-card>
      </el-col>
      <el-col :xs="24" :lg="8">
        <el-card shadow="never" class="page-card">
          <div class="panel-title">优先级分布</div>
          <div ref="priorityRef" class="chart" />
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="12" style="margin-top: 16px">
      <el-col :xs="24" :lg="12">
        <el-card shadow="never" class="page-card">
          <div class="panel-title">新增 / 完成趋势</div>
          <div ref="trendRef" class="chart" />
        </el-card>
      </el-col>
      <el-col :xs="24" :lg="12">
        <el-card shadow="never" class="page-card">
          <div class="panel-title" style="display: flex; align-items: center; justify-content: space-between">
            <span>累计流图</span>
            <el-radio-group v-model="cumulativeRange" size="small" @change="onCumulativeRangeChange">
              <el-radio-button value="30">近 30 天</el-radio-button>
              <el-radio-button value="90">近 90 天</el-radio-button>
            </el-radio-group>
          </div>
          <div ref="cumulativeRef" class="chart" />
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="12" style="margin-top: 16px">
      <el-col :xs="24" :lg="12">
        <el-card shadow="never" class="page-card">
          <div class="panel-title" style="display: flex; align-items: center; justify-content: space-between">
            <span>燃尽图</span>
            <span>
              <el-select v-model="burndownSprintId" size="small" style="width: 180px; margin-right: 8px" @change="loadBurndown">
                <el-option v-for="s in sprintOptions" :key="s.sprintId" :label="s.name" :value="s.sprintId" />
              </el-select>
              <el-radio-group v-model="burndownMetric" size="small" @change="loadBurndown">
                <el-radio-button value="COUNT">Issue 数</el-radio-button>
                <el-radio-button value="HOURS">预估工时</el-radio-button>
              </el-radio-group>
            </span>
          </div>
          <div ref="burndownRef" class="chart" />
        </el-card>
      </el-col>
      <el-col :xs="24" :lg="12">
        <el-card shadow="never" class="page-card">
          <div class="panel-title" style="display: flex; align-items: center; justify-content: space-between">
            <span>速度图（已关闭 Sprint）</span>
            <el-radio-group v-model="velocityMetric" size="small" @change="loadVelocity">
              <el-radio-button value="COUNT">Issue 数</el-radio-button>
              <el-radio-button value="HOURS">预估工时</el-radio-button>
            </el-radio-group>
          </div>
          <div ref="velocityRef" class="chart" />
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount, nextTick } from 'vue'
import * as echarts from 'echarts'
import dayjs from 'dayjs'
import { allProjects, listSprints } from '@/api/jira'
import { reportDashboard, reportBurndown, reportVelocity, reportCumulative } from '@/api/jira'

const projects = ref([])
const projectId = ref()
const sprints = ref([])

const dateRange = ref([dayjs().subtract(13, 'day').format('YYYY-MM-DD'), dayjs().format('YYYY-MM-DD')])
const cumulativeRange = ref('30')
const burndownSprintId = ref()
const burndownMetric = ref('COUNT')
const velocityMetric = ref('COUNT')

const dashboard = ref({})
const burndown = ref({})
const velocity = ref({})
const cumulative = ref({})

const statCards = computed(() => {
  const cat = Object.fromEntries((dashboard.value.category || []).map((c) => [c.category, c.value]))
  return [
    { label: 'Issue 总量', value: dashboard.value.total ?? 0, color: '#409eff' },
    { label: '待办', value: cat.TODO ?? 0, color: '#909399' },
    { label: '进行中', value: cat.DOING ?? 0, color: '#e6a23c' },
    { label: '完成', value: cat.DONE ?? 0, color: '#67c23a' }
  ]
})

const sprintOptions = computed(() => (sprints.value || []).filter((s) => s.status !== 'PLANNED'))

// ==================== 图表 ====================

const categoryRef = ref()
const assigneeRef = ref()
const priorityRef = ref()
const trendRef = ref()
const cumulativeRef = ref()
const burndownRef = ref()
const velocityRef = ref()
const charts = []

function initChart(el) {
  const chart = echarts.init(el)
  charts.push(chart)
  return chart
}

function renderCategory() {
  if (!categoryRef.value) return
  const data = (dashboard.value.category || []).map((c) => ({ name: c.name, value: c.value }))
  initChart(categoryRef.value).setOption({
    tooltip: { trigger: 'item', formatter: '{b}: {c}（{d}%）' },
    legend: { bottom: 0 },
    title: {
      text: String(dashboard.value.total ?? 0),
      subtext: '总量',
      left: 'center',
      top: '38%',
      textStyle: { fontSize: 28, fontWeight: 600 },
      subtextStyle: { fontSize: 12, color: '#909399' }
    },
    series: [
      {
        type: 'pie',
        radius: ['50%', '70%'],
        center: ['50%', '45%'],
        label: { formatter: '{b} {c}' },
        data
      }
    ]
  })
}

function renderAssignee() {
  if (!assigneeRef.value) return
  const rows = dashboard.value.byAssignee || []
  initChart(assigneeRef.value).setOption({
    tooltip: { trigger: 'axis' },
    grid: { left: 8, right: 16, top: 16, bottom: 8, containLabel: true },
    xAxis: { type: 'value', minInterval: 1 },
    yAxis: { type: 'category', data: rows.map((r) => r.name).reverse() },
    series: [
      {
        type: 'bar',
        data: rows.map((r) => r.value).reverse(),
        itemStyle: { color: '#409eff', borderRadius: [0, 4, 4, 0] },
        barWidth: '55%'
      }
    ]
  })
}

const priorityColor = { HIGHEST: '#f56c6c', HIGH: '#e6a23c', MEDIUM: '#409eff', LOW: '#67c23a', LOWEST: '#909399' }

function renderPriority() {
  if (!priorityRef.value) return
  const rows = dashboard.value.byPriority || []
  initChart(priorityRef.value).setOption({
    tooltip: { trigger: 'item', formatter: '{b}: {c}' },
    legend: { bottom: 0 },
    series: [
      {
        type: 'pie',
        radius: ['38%', '62%'],
        label: { formatter: '{b} {c}' },
        data: rows.map((r) => ({ name: r.name, value: r.value, itemStyle: { color: priorityColor[r.name] } }))
      }
    ]
  })
}

function renderTrend() {
  if (!trendRef.value) return
  const trend = dashboard.value.trend || {}
  initChart(trendRef.value).setOption({
    tooltip: { trigger: 'axis' },
    legend: { data: ['新增', '完成'], right: 0, top: 0 },
    grid: { left: 8, right: 16, top: 32, bottom: 8, containLabel: true },
    xAxis: { type: 'category', boundaryGap: false, data: (trend.dates || []).map((d) => d.slice(5)) },
    yAxis: { type: 'value', minInterval: 1 },
    series: [
      { name: '新增', type: 'line', smooth: true, areaStyle: { opacity: 0.12 }, itemStyle: { color: '#409eff' }, data: trend.created || [] },
      { name: '完成', type: 'line', smooth: true, areaStyle: { opacity: 0.12 }, itemStyle: { color: '#67c23a' }, data: trend.done || [] }
    ]
  })
}

function renderCumulative() {
  if (!cumulativeRef.value) return
  const dates = cumulative.value.dates || []
  const layers = [
    { key: 'DONE', name: '完成', color: '#67c23a' },
    { key: 'DOING', name: '进行中', color: '#e6a23c' },
    { key: 'TODO', name: '待办', color: '#909399' }
  ]
  initChart(cumulativeRef.value).setOption({
    tooltip: { trigger: 'axis' },
    legend: { data: layers.map((l) => l.name), right: 0, top: 0 },
    grid: { left: 8, right: 16, top: 32, bottom: 8, containLabel: true },
    xAxis: { type: 'category', boundaryGap: false, data: dates.map((d) => d.slice(5)) },
    yAxis: { type: 'value', minInterval: 1 },
    series: layers.map((l) => ({
      name: l.name,
      type: 'line',
      stack: 'cumulative',
      areaStyle: { opacity: 0.25, color: l.color },
      itemStyle: { color: l.color },
      emphasis: { focus: 'series' },
      data: cumulative.value[l.key] || []
    }))
  })
}

function renderBurndown() {
  if (!burndownRef.value) return
  const chart = initChart(burndownRef.value)
  const dates = burndown.value.dates
  if (!dates) {
    chart.setOption({ title: { text: '选择 Sprint 查看燃尽图', left: 'center', top: '45%', textStyle: { fontSize: 13, color: '#909399', fontWeight: 400 } } })
    return
  }
  chart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { data: ['实际剩余', '理想线'], right: 0, top: 0 },
    grid: { left: 8, right: 16, top: 32, bottom: 8, containLabel: true },
    xAxis: { type: 'category', boundaryGap: false, data: dates.map((d) => d.slice(5)) },
    yAxis: { type: 'value', minInterval: burndown.value.metric === 'COUNT' ? 1 : 0 },
    series: [
      { name: '实际剩余', type: 'line', smooth: true, itemStyle: { color: '#409eff' }, data: burndown.value.actual || [] },
      { name: '理想线', type: 'line', itemStyle: { color: '#f56c6c' }, lineStyle: { type: 'dashed' }, data: burndown.value.ideal || [] }
    ]
  })
}

function renderVelocity() {
  if (!velocityRef.value) return
  const chart = initChart(velocityRef.value)
  const rows = velocity.value.sprints || []
  if (!velocity.value.enough) {
    chart.setOption({ title: { text: '已关闭 Sprint 少于 2 个，暂无速度统计', left: 'center', top: '45%', textStyle: { fontSize: 13, color: '#909399', fontWeight: 400 } } })
    return
  }
  chart.setOption({
    tooltip: { trigger: 'axis' },
    grid: { left: 8, right: 16, top: 24, bottom: 8, containLabel: true },
    xAxis: { type: 'category', data: rows.map((r) => r.name) },
    yAxis: { type: 'value', minInterval: velocity.value.metric === 'COUNT' ? 1 : 0 },
    series: [
      {
        name: '完成量',
        type: 'bar',
        data: rows.map((r) => r.value),
        itemStyle: { color: '#409eff', borderRadius: [4, 4, 0, 0] },
        barWidth: '45%',
        markLine: {
          silent: true,
          symbol: 'none',
          lineStyle: { color: '#f56c6c', type: 'dashed' },
          label: { formatter: `平均 ${velocity.value.average}` },
          data: [{ yAxis: velocity.value.average }]
        }
      }
    ]
  })
}

// ==================== 数据加载 ====================

function renderDashboard() {
  nextTick(() => {
    renderCategory()
    renderAssignee()
    renderPriority()
    renderTrend()
  })
}

function loadDashboardAndCumulative() {
  loadDashboard()
  loadCumulative()
}

function loadDashboard() {
  if (!projectId.value) {
    dashboard.value = {}
    return
  }
  const [beginDate, endDate] = dateRange.value || []
  reportDashboard({ projectId: projectId.value, beginDate, endDate }).then((res) => {
    dashboard.value = res || {}
    renderDashboard()
  })
}

function loadCumulative() {
  if (!projectId.value) return
  const params = { projectId: projectId.value }
  if (cumulativeRange.value === 'custom') {
    const [beginDate, endDate] = dateRange.value || []
    params.beginDate = beginDate
    params.endDate = endDate
  } else {
    params.beginDate = dayjs().subtract(Number(cumulativeRange.value) - 1, 'day').format('YYYY-MM-DD')
    params.endDate = dayjs().format('YYYY-MM-DD')
  }
  reportCumulative(params).then((res) => {
    cumulative.value = res || {}
    nextTick(renderCumulative)
  })
}

function onCumulativeRangeChange() {
  loadCumulative()
}

function loadSprints() {
  if (!projectId.value) return
  listSprints(projectId.value).then((res) => {
    sprints.value = res || []
    const active = sprints.value.find((s) => s.status === 'ACTIVE')
    const first = sprintOptions.value[0]
    burndownSprintId.value = active ? active.sprintId : first ? first.sprintId : undefined
    loadBurndown()
  })
}

function loadBurndown() {
  if (!burndownSprintId.value) {
    burndown.value = {}
    nextTick(renderBurndown)
    return
  }
  reportBurndown({ sprintId: burndownSprintId.value, metric: burndownMetric.value }).then((res) => {
    burndown.value = res || {}
    nextTick(renderBurndown)
  }).catch(() => {
    burndown.value = {}
    nextTick(renderBurndown)
  })
}

function loadVelocity() {
  if (!projectId.value) return
  reportVelocity({ projectId: projectId.value, metric: velocityMetric.value }).then((res) => {
    velocity.value = res || {}
    nextTick(renderVelocity)
  })
}

function loadAll() {
  loadDashboard()
  loadCumulative()
  if (projectId.value) {
    loadSprints()
    loadVelocity()
  }
}

function onResize() {
  charts.forEach((c) => c.resize())
}

onMounted(() => {
  window.addEventListener('resize', onResize)
  allProjects().then((res) => {
    projects.value = res || []
    if (projects.value.length === 1) {
      projectId.value = projects.value[0].projectId
    }
    // 未选项目时按数据权限聚合全部可见项目（速度图/燃尽图需先选项目）
    loadAll()
    if (!projectId.value) {
      nextTick(() => {
        renderBurndown()
        renderVelocity()
      })
    }
  })
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', onResize)
  charts.forEach((c) => c.dispose())
})
</script>

<style scoped>
.panel-title {
  font-size: 13px;
  font-weight: 600;
  color: #303133;
  margin-bottom: 8px;
}

.chart {
  height: 280px;
}
</style>
