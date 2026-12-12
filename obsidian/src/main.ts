import {
  App, ItemView, Modal, Notice, Platform, Plugin, PluginSettingTab, Setting, TAbstractFile, TFile, WorkspaceLeaf,
  debounce, moment, normalizePath, setIcon,
} from 'obsidian'
import { TrainingData, HistoryItem } from 'training-core'

// The Training plugin: reads the data folder (logs/, programs/, body/) with the shared parser and shows
// the next session, history and weekly volume, and writes a log block to fill in. Numbers only: nothing
// here labels a lift as stalled.

const VIEW = 'training-view'

interface Settings {
  /** Data folder relative to the vault root; empty = the vault root. */
  folder: string
  /** Program file (relative to the data folder) last chosen in the view. */
  program: string
}

const DEFAULTS: Settings = { folder: '', program: '' }

type Tab = 'next' | 'history' | 'volume' | 'problems'

export default class TrainingPlugin extends Plugin {
  settings: Settings = { ...DEFAULTS }
  private training: TrainingData | null = null

  async onload() {
    this.settings = { ...DEFAULTS, ...(await this.loadData()) }
    this.registerView(VIEW, (leaf) => new TrainingView(leaf, this))
    this.addRibbonIcon('dumbbell', 'Training', () => this.openView())
    this.addCommand({ id: 'open', name: 'Open training view', callback: () => this.openView() })
    this.addCommand({ id: 'log-next', name: 'Create log for the next session', callback: () => this.createLog() })
    this.addCommand({ id: 'combined', name: 'Create combined log', callback: () => this.combinedLog() })
    this.addCommand({ id: 'check', name: 'Check training files', callback: () => this.check() })
    this.addSettingTab(new TrainingSettingTab(this.app, this))

    // any change under the data folder: parse again (once things settle) and redraw open views
    const changed = debounce(() => this.reload(), 800, true)
    const watch = (f: TAbstractFile) => { if (this.relative(f.path) !== null) changed() }
    this.registerEvent(this.app.vault.on('modify', watch))
    this.registerEvent(this.app.vault.on('create', watch))
    this.registerEvent(this.app.vault.on('delete', watch))
    this.registerEvent(this.app.vault.on('rename', (f, old) => { if (this.relative(f.path) !== null || this.relative(old) !== null) changed() }))
  }

  async saveSettings() { await this.saveData(this.settings) }

  private base(): string { return this.settings.folder.trim() ? normalizePath(this.settings.folder.trim()) : '' }

  /** Path inside the data folder (`logs/x.md`) for a vault path, or null when it is not a data file. */
  relative(path: string): string | null {
    const base = this.base()
    const rel = base ? (path.startsWith(base + '/') ? path.slice(base.length + 1) : null) : path
    if (rel === null || !rel.endsWith('.md')) return null
    return /^(logs|programs)\//.test(rel) || /^body\/bw-\d{4}\.md$/.test(rel) ? rel : null
  }

  vaultPath(rel: string): string { return this.base() ? normalizePath(`${this.base()}/${rel}`) : normalizePath(rel) }

  async data(): Promise<TrainingData> {
    if (this.training) return this.training
    const files = this.app.vault.getMarkdownFiles().filter((f) => this.relative(f.path) !== null)
    const texts = await Promise.all(files.map((f) => this.app.vault.cachedRead(f)))
    this.training = new TrainingData(files.map((f) => this.relative(f.path)!), texts)
    return this.training
  }

  async reload() {
    this.training = null
    for (const leaf of this.app.workspace.getLeavesOfType(VIEW)) {
      if (leaf.view instanceof TrainingView) await leaf.view.render()
    }
  }

  async openView(tab?: Tab) {
    let leaf = this.app.workspace.getLeavesOfType(VIEW)[0]
    if (!leaf) {
      leaf = (Platform.isMobile ? this.app.workspace.getLeaf(true) : this.app.workspace.getRightLeaf(false)) ?? this.app.workspace.getLeaf(true)
      await leaf.setViewState({ type: VIEW, active: true })
    }
    this.app.workspace.revealLeaf(leaf)
    if (tab && leaf.view instanceof TrainingView) { leaf.view.tab = tab; await leaf.view.render() }
  }

  /** The program to show: the last one chosen if it still exists, else the one logged last. */
  async program(): Promise<string | null> {
    const d = await this.data()
    const files = d.programs().map((p) => p.file)
    return files.includes(this.settings.program) ? this.settings.program : d.defaultProgram() ?? null
  }

  today(): string { return moment().format('YYYY-MM-DD') }

  /** Writes the next session as a log block to fill in: logs/DATE.md, added to the end if that file exists. */
  async createLog() {
    const d = await this.data()
    const program = await this.program()
    const next = program ? d.next(program, this.today()) : null
    if (!next) { new Notice('No program found in programs/'); return }
    const path = this.vaultPath(`logs/${next.date}.md`)
    const existing = this.app.vault.getAbstractFileByPath(path)
    let file: TFile
    if (existing instanceof TFile) {
      const old = await this.app.vault.read(existing)
      // this session is already in the file (created earlier today): just open it
      const header = `# ${next.date} ${next.session}`
      if (!old.split('\n').some((l) => l.trim() === header || l.trim().startsWith(header + ' '))) {
        await this.app.vault.modify(existing, old.replace(/\s*$/, '') + '\n\n' + next.logText)
      }
      file = existing
    } else {
      const folder = this.vaultPath('logs')
      if (!this.app.vault.getAbstractFileByPath(folder)) await this.app.vault.createFolder(folder)
      file = await this.app.vault.create(path, next.logText)
    }
    await this.app.workspace.getLeaf(false).openFile(file)
    new Notice(`${next.session}: fill in the [ ] on each line as you go`)
  }

  /** Asks for a date range (with program runs to pick from) and writes generated/log-FROM-to-TO.md. */
  async combinedLog() {
    const d = await this.data()
    if (!d.firstLogDay()) { new Notice('Nothing logged yet'); return }
    new CombinedLogModal(this.app, this, d).open()
  }

  async writeCombined(d: TrainingData, from: string, to: string) {
    const text = d.combinedLog(from, to, this.today())
    const rel = d.combinedLogPath(from, to)
    if (text == null || rel == null) { new Notice('Dates must be YYYY-MM-DD'); return }
    const path = this.vaultPath(rel)
    const folder = this.vaultPath('generated')
    if (!this.app.vault.getAbstractFileByPath(folder)) await this.app.vault.createFolder(folder)
    const existing = this.app.vault.getAbstractFileByPath(path)
    let file: TFile
    if (existing instanceof TFile) { await this.app.vault.modify(existing, text); file = existing }
    else file = await this.app.vault.create(path, text)
    await this.app.workspace.getLeaf(false).openFile(file)
  }

  async check() {
    const d = await this.data()
    const errors = d.problems.filter((p) => p.error).length
    new Notice(`${d.summary}; ${errors} errors, ${d.problems.length - errors} warnings`)
    if (d.problems.length > 0) await this.openView('problems')
  }

  async openAt(rel: string, line: number) {
    const file = this.app.vault.getAbstractFileByPath(this.vaultPath(rel))
    if (file instanceof TFile) await this.app.workspace.getLeaf(false).openFile(file, { eState: { line: Math.max(0, line - 1) } })
  }
}

class TrainingView extends ItemView {
  tab: Tab = 'next'
  private exercise: string | null = null
  private query = ''
  private volumeEnd: string | null = null

  constructor(leaf: WorkspaceLeaf, private plugin: TrainingPlugin) { super(leaf) }

  getViewType() { return VIEW }
  getDisplayText() { return 'Training' }
  getIcon() { return 'dumbbell' }

  async onOpen() { await this.render() }

  async render() {
    const root = this.contentEl
    root.empty()
    root.addClass('training-view')
    const d = await this.plugin.data()

    const tabs = root.createDiv('training-tabs')
    const names: [Tab, string][] = [['next', 'Next'], ['history', 'History'], ['volume', 'Volume'], ['problems', `Problems${d.problems.length ? ` (${d.problems.length})` : ''}`]]
    for (const [id, label] of names) {
      const b = tabs.createEl('button', { text: label, cls: id === this.tab ? 'is-active' : '' })
      b.onclick = () => { this.tab = id; this.render() }
    }
    const body = root.createDiv('training-body')
    if (this.tab === 'next') await this.renderNext(body, d)
    else if (this.tab === 'history') this.renderHistory(body, d)
    else if (this.tab === 'volume') this.renderVolume(body, d)
    else this.renderProblems(body, d)
  }

  private async renderNext(el: HTMLElement, d: TrainingData) {
    const programs = d.programs()
    if (programs.length === 0) {
      el.createEl('p', { text: `No program in ${this.plugin.vaultPath('programs')}. Set the data folder in the plugin settings.`, cls: 'training-muted' })
      return
    }
    const current = await this.plugin.program()
    if (programs.length > 1) {
      const pick = el.createEl('select', { cls: 'dropdown training-program' })
      for (const p of programs) pick.createEl('option', { text: p.name, value: p.file }).selected = p.file === current
      pick.onchange = async () => { this.plugin.settings.program = pick.value; await this.plugin.saveSettings(); this.render() }
    }
    const n = current ? d.next(current, this.plugin.today()) : null
    if (!n) return
    const head = el.createDiv('training-head')
    head.createDiv({ text: 'NEXT', cls: 'training-label' })
    const title = head.createDiv('training-title')
    title.createSpan({ text: n.session })
    if (n.deload) title.createSpan({ text: 'Deload', cls: 'training-pill' })
    head.createDiv({ text: `${n.program} · meso ${n.meso}, week ${n.micro}`, cls: 'training-muted' })
    for (const note of n.notes) el.createDiv({ text: note, cls: 'training-muted training-note' })

    let lastGroup: string | null = null
    let block: HTMLElement | null = null
    for (const l of n.lines) {
      // lines of one group (a superset) share a box
      if (!block || !l.group || l.group !== lastGroup) block = el.createDiv('training-block')
      lastGroup = l.group || null
      const line = block.createDiv('training-line')
      const top = line.createDiv('training-line-top')
      if (l.group) top.createSpan({ text: l.group, cls: 'training-group' })
      top.createSpan({ text: l.name, cls: 'training-name' })
      const what = [l.sets, l.load].filter((s) => s).join('  ·  ')
      if (what) line.createDiv({ text: what, cls: 'training-what' })
      const more = [l.how, ...l.details].filter((s) => s).join(' · ')
      if (more) line.createDiv({ text: more, cls: 'training-muted' })
      if (l.last) line.createDiv({ text: `Last ${l.last}`, cls: 'training-muted' })
      if (l.alternatives.length) line.createDiv({ text: `Or: ${l.alternatives.join(' | ')}`, cls: 'training-muted' })
      for (const note of l.notes) line.createDiv({ text: note, cls: 'training-muted training-note' })
    }
    const b = el.createEl('button', { text: "Create today's log", cls: 'mod-cta training-wide' })
    b.onclick = () => this.plugin.createLog()
    el.createDiv({ text: `Writes ${this.plugin.vaultPath(`logs/${n.date}.md`)} with every line ready; fill in the [ ] as you go.`, cls: 'training-muted training-small' })
  }

  private renderHistory(el: HTMLElement, d: TrainingData) {
    if (this.exercise) return this.renderExercise(el, d, this.exercise)
    const all = d.exercises()
    const combined = el.createEl('button', { text: 'Combined log...', cls: 'training-wide' })
    combined.onclick = () => this.plugin.combinedLog()
    const search = el.createEl('input', { type: 'search', placeholder: 'Find an exercise', cls: 'training-wide' })
    search.value = this.query
    const list = el.createDiv()
    const draw = () => {
      list.empty()
      const q = this.query.trim().toLowerCase()
      const shown = all.filter((e) => !q || e.name.toLowerCase().includes(q))
      if (shown.length === 0) list.createEl('p', { text: all.length ? 'No exercise matches.' : 'Nothing logged yet.', cls: 'training-muted' })
      for (const e of shown) {
        const row = list.createDiv('training-row training-click')
        row.createDiv({ text: e.name, cls: 'training-name' })
        const bits = [`last ${e.last}`, e.sessions === 1 ? '1 session' : `${e.sessions} sessions`]
        if (e.bestE1rm > 0) bits.push(`best e1RM ${Math.round(e.bestE1rm)} kg`)
        row.createDiv({ text: bits.join(' · '), cls: 'training-muted' })
        row.onclick = () => { this.exercise = e.name; this.render() }
      }
    }
    search.oninput = () => { this.query = search.value; draw() }
    draw()
  }

  private renderExercise(el: HTMLElement, d: TrainingData, name: string) {
    const back = el.createEl('button', { cls: 'clickable-icon training-back' })
    setIcon(back, 'arrow-left')
    back.createSpan({ text: 'All exercises' })
    back.onclick = () => { this.exercise = null; this.render() }
    el.createEl('h4', { text: d.canonical(name) })
    const rows = d.history(name)
    const counted = rows.filter((r) => r.counted && r.e1rm > 0)
    const best = counted.reduce<HistoryItem | null>((a, r) => (!a || r.e1rm > a.e1rm ? r : a), null)
    el.createDiv({
      text: [`${rows.filter((r) => r.counted).length} sessions`, best ? `best e1RM ${Math.round(best.e1rm)} kg (${best.date})` : ''].filter((s) => s).join(' · '),
      cls: 'training-muted',
    })
    if (counted.length >= 2) this.chart(el, counted)
    for (const r of [...rows].reverse()) {
      const row = el.createDiv('training-row')
      const top = row.createDiv('training-line-top')
      top.createSpan({ text: r.date, cls: 'training-name' })
      if (!r.counted) top.createSpan({ text: 'Not counted', cls: 'training-pill' })
      row.createDiv({ text: r.result, cls: r.counted ? '' : 'training-muted' })
      if (r.best) row.createDiv({ text: `best ${r.best} · e1RM ${Math.round(r.e1rm)} kg`, cls: 'training-muted' })
    }
  }

  /** Estimated 1RM per session: one series, so no legend; tap a point to read it. */
  private chart(el: HTMLElement, rows: HistoryItem[]) {
    const box = el.createDiv('training-chart')
    box.createDiv({ text: 'Estimated 1RM per session (kg)', cls: 'training-small' })
    const caption = box.createDiv({ cls: 'training-muted training-small' })
    const values = rows.map((r) => r.e1rm)
    const lo = Math.min(...values), hi = Math.max(...values)
    const flat = hi - lo < 0.5
    const W = 300, H = 110, P = 8
    const x = (i: number) => P + ((W - 2 * P) * i) / (rows.length - 1)
    const y = (v: number) => (flat ? H / 2 : P + (H - 2 * P) * (1 - (v - lo) / (hi - lo)))
    const svg = box.createSvg('svg', { attr: { viewBox: `0 0 ${W} ${H}`, class: 'training-svg' } })
    for (const g of flat ? [H / 2] : [P, H - P]) svg.createSvg('line', { attr: { x1: 0, x2: W, y1: g, y2: g, class: 'training-guide' } })
    svg.createSvg('polyline', { attr: { points: rows.map((r, i) => `${x(i)},${y(r.e1rm)}`).join(' '), class: 'training-series' } })
    const show = (i: number) => { const r = rows[i]; caption.setText(`${r.date}: ${r.best} · e1RM ${Math.round(r.e1rm)}`) }
    rows.forEach((r, i) => {
      const c = svg.createSvg('circle', { attr: { cx: x(i), cy: y(r.e1rm), r: 4, class: 'training-point' } })
      c.addEventListener('click', () => show(i))
    })
    show(rows.length - 1)
    const axis = box.createDiv('training-axis training-muted training-small')
    axis.createSpan({ text: `${rows[0].date}` })
    axis.createSpan({ text: flat ? `${Math.round(hi)} kg` : `${Math.round(lo)}-${Math.round(hi)} kg` })
    axis.createSpan({ text: `${rows[rows.length - 1].date}` })
  }

  private renderVolume(el: HTMLElement, d: TrainingData) {
    const WEEKS = 8
    const today = this.plugin.today()
    if (!this.volumeEnd) {
      // the window ends this week; with nothing logged in it, at the last week with sets
      const recent = d.volume(today, WEEKS).tags.length > 0
      this.volumeEnd = recent ? today : d.lastVolumeWeek() ?? today
    }
    const v = d.volume(this.volumeEnd, WEEKS)
    const head = el.createDiv('training-line-top')
    head.createDiv({ text: 'Hard sets per muscle', cls: 'training-name training-grow' })
    const shift = (weeks: number) => {
      const end = moment(this.volumeEnd).add(weeks, 'weeks')
      this.volumeEnd = end.isAfter(moment()) ? today : end.format('YYYY-MM-DD')
      this.render()
    }
    const prev = head.createEl('button', { cls: 'clickable-icon', attr: { 'aria-label': 'Earlier weeks' } })
    setIcon(prev, 'chevron-left')
    prev.onclick = () => shift(-WEEKS)
    const next = head.createEl('button', { cls: 'clickable-icon', attr: { 'aria-label': 'Later weeks' } })
    setIcon(next, 'chevron-right')
    next.onclick = () => shift(WEEKS)
    el.createDiv({ text: `Weeks starting Monday, ${v.weeks[0]} to ${v.weeks[v.weeks.length - 1]}`, cls: 'training-muted training-small' })
    if (v.tags.length === 0) {
      el.createEl('p', { text: 'No tagged sets in these weeks. Tag exercises with #muscle in the program or log to count them.', cls: 'training-muted' })
    } else {
      const table = el.createEl('table', { cls: 'training-table' })
      const hr = table.createEl('tr')
      hr.createEl('th')
      for (const w of v.weeks) hr.createEl('th', { text: moment(w).format('D/M') })
      v.tags.forEach((tag, i) => {
        const tr = table.createEl('tr')
        tr.createEl('td', { text: tag, cls: 'training-tag' })
        Array.from(v.counts[i]).forEach((n, j) => {
          tr.createEl('td', { text: n ? String(n) : '·', cls: j === v.weeks.length - 1 ? 'training-current' : n ? '' : 'training-muted' })
        })
      })
    }
    if (v.untagged.length) el.createDiv({ text: `Not tagged: ${v.untagged.join(', ')}`, cls: 'training-muted training-small' })
  }

  private renderProblems(el: HTMLElement, d: TrainingData) {
    el.createDiv({ text: d.summary, cls: 'training-muted' })
    if (d.problems.length === 0) { el.createEl('p', { text: 'No errors or warnings.' }); return }
    for (const p of d.problems) {
      const row = el.createDiv('training-row training-click')
      row.createDiv({ text: `${p.file}:${p.line}`, cls: p.error ? 'training-error' : 'training-name' })
      row.createDiv({ text: p.message, cls: 'training-muted' })
      row.onclick = () => this.plugin.openAt(p.file, p.line)
    }
  }
}

/** Date range for a combined log; each program run is a one-tap range. */
class CombinedLogModal extends Modal {
  constructor(app: App, private plugin: TrainingPlugin, private d: TrainingData) { super(app) }

  onOpen() {
    const el = this.contentEl
    el.addClass('training-view')
    this.titleEl.setText('Combined log')
    el.createDiv({ text: 'Every session between two dates in one file, with maxes, next session and last weights at the end of the range on top.', cls: 'training-muted training-small' })
    let from = this.d.firstLogDay()!, to = this.d.lastLogDay()!
    const dates = el.createDiv('training-dates')
    const fromIn = dates.createEl('input', { type: 'date', value: from })
    dates.createSpan({ text: 'to' })
    const toIn = dates.createEl('input', { type: 'date', value: to })
    fromIn.onchange = () => { from = fromIn.value }
    toIn.onchange = () => { to = toIn.value }
    const set = (f: string, t: string) => { from = f; to = t; fromIn.value = f; toIn.value = t }

    el.createDiv({ text: 'Ranges', cls: 'training-label' })
    const all = el.createDiv('training-row training-click')
    all.createDiv({ text: 'All logs', cls: 'training-name' })
    all.createDiv({ text: `${this.d.firstLogDay()} to ${this.d.lastLogDay()}`, cls: 'training-muted' })
    all.onclick = () => set(this.d.firstLogDay()!, this.d.lastLogDay()!)
    for (const r of this.d.runs()) {
      const row = el.createDiv('training-row training-click')
      row.createDiv({ text: r.label, cls: 'training-name' })
      const what = `${r.from} to ${r.to} · ${r.sessions === 1 ? '1 session' : `${r.sessions} sessions`}` + (r.program ? '' : ' · no program file')
      row.createDiv({ text: what, cls: 'training-muted' })
      row.onclick = () => set(r.from, r.to)
    }

    const b = el.createEl('button', { text: 'Create', cls: 'mod-cta training-wide' })
    b.onclick = async () => {
      if (!from || !to || to < from) { new Notice('Pick a start date on or before the end date'); return }
      this.close()
      await this.plugin.writeCombined(this.d, from, to)
    }
    el.createDiv({ text: `Writes ${this.plugin.vaultPath('generated')}/log-FROM-to-TO.md; making it again replaces it. The parser never reads generated/.`, cls: 'training-muted training-small' })
  }

  onClose() { this.contentEl.empty() }
}

class TrainingSettingTab extends PluginSettingTab {
  constructor(app: App, private plugin: TrainingPlugin) { super(app, plugin) }

  display() {
    const el = this.containerEl
    el.empty()
    new Setting(el)
      .setName('Data folder')
      .setDesc('Folder with logs/, programs/ and body/, relative to the vault root. Leave empty for the vault root.')
      .addText((t) => t
        .setPlaceholder('training')
        .setValue(this.plugin.settings.folder)
        .onChange(async (v) => { this.plugin.settings.folder = v; await this.plugin.saveSettings(); await this.plugin.reload() }))
  }
}
