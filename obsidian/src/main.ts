import {
  App, ItemView, Modal, Notice, Platform, Plugin, PluginSettingTab, Setting, TAbstractFile, TFile, WorkspaceLeaf,
  debounce, moment, normalizePath, setIcon,
} from 'obsidian'
import {
  TrainingData, HistoryItem, FormLineView, BodySeriesView, logFormOf, fillLogText, addBodyText, bodyLabelOf, bodyUnitOf, isBodyName,
} from 'training-core'

// The Training plugin: reads the data folder (logs/, programs/, body/) with the shared parser and shows
// the next session, history and volume, and writes a log block to fill in. Numbers only: nothing
// here labels a lift as stalled.

const VIEW = 'training-view'

interface Settings {
  /** Data folder relative to the vault root; empty = the vault root. */
  folder: string
  /** Program file (relative to the data folder) last chosen in the view. */
  program: string
  /** Fill-in form: a Log tab with weight and reps fields, so the [ ] need not be typed. On by default. */
  form: boolean
  /** Fill-in form entries not saved yet, by `vault path:line`, so closing Obsidian does not lose them. */
  drafts: Record<string, Draft>
  /** Volume tab: a column per period (day, week, month) over the last length units (0: all), and the number shown. */
  volume: VolumeSettings
  /** Body tab: the measurement shown (a body log column) and how many months back, 0 for all. */
  body: { metric: string, months: number }
}

interface VolumeSettings { period: string, length: number, unit: string, number: string, all: boolean }

interface Draft { name: string, load: string, values: string[] }

const DEFAULTS: Settings = { folder: '', program: '', form: true, drafts: {}, volume: { period: 'week', length: 8, unit: 'week', number: 'latest', all: false }, body: { metric: 'bw', months: 3 } }

type Tab = 'next' | 'log' | 'history' | 'volume' | 'body' | 'problems'

export default class TrainingPlugin extends Plugin {
  settings: Settings = { ...DEFAULTS }
  private training: TrainingData | null = null

  async onload() {
    this.settings = { ...DEFAULTS, ...(await this.loadData()) }
    this.settings.volume = { ...DEFAULTS.volume, ...this.settings.volume }
    this.settings.body = { ...DEFAULTS.body, ...this.settings.body }
    this.registerView(VIEW, (leaf) => new TrainingView(leaf, this))
    this.addRibbonIcon('dumbbell', 'Training', () => this.openView())
    this.addCommand({ id: 'open', name: 'Open training view', callback: () => this.openView() })
    this.addCommand({ id: 'log-next', name: 'Create log for the next session', callback: () => this.createLog() })
    this.addCommand({
      id: 'fill-in', name: 'Fill in log',
      checkCallback: (checking) => { if (!this.settings.form) return false; if (!checking) this.openView('log'); return true },
    })
    this.addCommand({ id: 'combined', name: 'Create combined log', callback: () => this.combinedLog() })
    this.addCommand({ id: 'bodyweight', name: "Log today's body measurements", callback: () => this.logBody() })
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

  /** Saves the settings (with form drafts) a moment after the last keystroke. */
  saveSoon = debounce(() => this.saveSettings(), 1000, true)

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

  /**
   * The log the fill-in form edits: [preferred] if it still exists, else the open note when it is a log,
   * else today's log, else the newest log file.
   */
  logTarget(preferred: string | null): TFile | null {
    const isLog = (f: TAbstractFile | null): f is TFile => f instanceof TFile && (this.relative(f.path) ?? '').startsWith('logs/')
    const pick = preferred ? this.app.vault.getAbstractFileByPath(preferred) : null
    if (isLog(pick)) return pick
    const active = this.app.workspace.getActiveFile()
    if (isLog(active)) return active
    const today = this.app.vault.getAbstractFileByPath(this.vaultPath(`logs/${this.today()}.md`))
    if (isLog(today)) return today
    const logs = this.app.vault.getMarkdownFiles().filter((f) => isLog(f)).sort((a, b) => a.path.localeCompare(b.path))
    return logs.length ? logs[logs.length - 1] : null
  }

  async openView(tab?: Tab, logFile?: string) {
    let leaf = this.app.workspace.getLeavesOfType(VIEW)[0]
    if (!leaf) {
      leaf = (Platform.isMobile ? this.app.workspace.getLeaf(true) : this.app.workspace.getRightLeaf(false)) ?? this.app.workspace.getLeaf(true)
      await leaf.setViewState({ type: VIEW, active: true })
    }
    this.app.workspace.revealLeaf(leaf)
    if (tab && leaf.view instanceof TrainingView) {
      leaf.view.tab = tab
      if (logFile) leaf.view.formFile = logFile
      await leaf.view.render()
    }
  }

  /** The program to show: the last one chosen if it still exists, else the one logged last. */
  async program(): Promise<string | null> {
    const d = await this.data()
    const files = d.programs().map((p) => p.file)
    return files.includes(this.settings.program) ? this.settings.program : d.defaultProgram() ?? null
  }

  today(): string { return moment().format('YYYY-MM-DD') }

  /** Asks for today's bodyweight and adds it to body/bw-YYYY.md (its bw column), as the app does. */
  /** Asks for today's bodyweight, waist, … and adds a line to body/bw-YYYY.md. */
  async logBody() {
    const d = await this.data()
    new BodyModal(this.app, d.body(), async (names, values) => {
      const date = this.today()
      const path = this.vaultPath(`body/bw-${date.slice(0, 4)}.md`)
      const file = this.app.vault.getAbstractFileByPath(path)
      const old = file instanceof TFile ? await this.app.vault.read(file) : null
      const text = addBodyText(old, date, names, Float64Array.from(values))
      if (text == null) return
      if (file instanceof TFile) await this.app.vault.modify(file, text)
      else {
        const dir = path.slice(0, path.lastIndexOf('/'))
        if (dir && !this.app.vault.getAbstractFileByPath(dir)) await this.app.vault.createFolder(dir)
        await this.app.vault.create(path, text)
      }
      new Notice('Saved ' + names.map((n, i) => `${bodyLabelOf(n).toLowerCase()} ${withUnit(values[i], bodyUnitOf(n))}`).join(', '))
    }).open()
  }

  /** Writes the next session as a log block to fill in: logs/DATE.md, added to the end if that file exists. */
  /** The session chosen in the Next tab instead of the one due ("" = the one due); not kept between restarts. */
  chosen = ''

  async createLog() {
    const d = await this.data()
    const program = await this.program()
    const next = program ? d.nextAs(program, this.today(), this.chosen) : null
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
    this.chosen = ''
    if (this.settings.form) {
      await this.openView('log', file.path)
      new Notice(`${next.session}: enter each set as you go, then Save`)
      return
    }
    await this.app.workspace.getLeaf(false).openFile(file)
    new Notice(`${next.session}: fill in the [ ] on each line as you go`)
  }

  /**
   * Skips the session shown without training: a log with only its header (a header with no exercise
   * lines marks the session as done), so the program moves on and no weights change.
   */
  async skipSession() {
    const d = await this.data()
    const program = await this.program()
    const next = program ? d.nextAs(program, this.today(), this.chosen) : null
    if (!next) { new Notice('No program found in programs/'); return }
    const header = `# ${next.date} ${next.session} #skipped`
    const path = this.vaultPath(`logs/${next.date}.md`)
    const existing = this.app.vault.getAbstractFileByPath(path)
    if (existing instanceof TFile) {
      const old = await this.app.vault.read(existing)
      await this.app.vault.modify(existing, old.replace(/\s*$/, '') + '\n\n' + header + '\n')
    } else {
      const folder = this.vaultPath('logs')
      if (!this.app.vault.getAbstractFileByPath(folder)) await this.app.vault.createFolder(folder)
      await this.app.vault.create(path, header + '\n')
    }
    this.chosen = ''
    new Notice(`Skipped ${next.session}`)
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
  /** Fill-in form: the log file (vault path), the session (header line), and unsaved fields per line. */
  formFile: string | null = null
  private formSession: number | null = null

  /** The unsaved entry for a line; one left from an older version of the file (another exercise there now) is dropped. */
  private draftOf(path: string, l: FormLineView): Draft | null {
    const d = this.plugin.settings.drafts[`${path}:${l.line}`]
    return d && d.name === l.name ? d : null
  }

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
    if (this.tab === 'log' && !this.plugin.settings.form) this.tab = 'next'
    const names: [Tab, string][] = [['next', 'Next'], ...(this.plugin.settings.form ? [['log', 'Log'] as [Tab, string]] : []), ['history', 'History'], ['volume', 'Volume'], ['body', 'Body'], ['problems', `Problems${d.problems.length ? ` (${d.problems.length})` : ''}`]]
    for (const [id, label] of names) {
      const b = tabs.createEl('button', { text: label, cls: id === this.tab ? 'is-active' : '' })
      b.onclick = () => { this.tab = id; this.render() }
    }
    const body = root.createDiv('training-body')
    if (this.tab === 'next') await this.renderNext(body, d)
    else if (this.tab === 'log') await this.renderLog(body)
    else if (this.tab === 'history') this.renderHistory(body, d)
    else if (this.tab === 'volume') this.renderVolume(body, d)
    else if (this.tab === 'body') this.renderBody(body, d)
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
      pick.onchange = async () => { this.plugin.settings.program = pick.value; this.plugin.chosen = ''; await this.plugin.saveSettings(); this.render() }
    }
    const n = current ? d.nextAs(current, this.plugin.today(), this.plugin.chosen) : null
    if (!n) return
    const head = el.createDiv('training-head')
    head.createDiv({ text: 'NEXT', cls: 'training-label' })
    const title = head.createDiv('training-title')
    if (n.sessions.length > 1) {
      // train another session of this meso instead of the one due
      const pick = title.createEl('select', { cls: 'dropdown training-session' })
      for (const name of n.sessions) pick.createEl('option', { text: name === n.due ? name : `${name} (instead of ${n.due})`, value: name }).selected = name === n.session
      pick.onchange = () => { this.plugin.chosen = pick.value === n.due ? '' : pick.value; this.render() }
    } else title.createSpan({ text: n.session })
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
    const skip = el.createEl('button', { text: `Skip ${n.session}`, cls: 'training-wide' })
    skip.onclick = () => {
      const m = new Modal(this.app)
      m.titleEl.setText(`Skip ${n.session}?`)
      m.contentEl.createEl('p', { text: `Writes ${this.plugin.vaultPath(`logs/${n.date}.md`)} with only the header, so the program moves on to the next session. No weights change.` })
      const row = m.contentEl.createDiv('modal-button-container')
      row.createEl('button', { text: 'Cancel' }).onclick = () => m.close()
      const ok = row.createEl('button', { text: 'Skip', cls: 'mod-warning' })
      ok.onclick = async () => { m.close(); await this.plugin.skipSession(); this.render() }
      m.open()
    }
    const bw = el.createEl('button', { text: 'Log body measurements', cls: 'training-wide' })
    bw.onclick = () => this.plugin.logBody()
  }

  /** The fill-in form: one box per exercise (a superset shares one), a weight field and a field per set. */
  private async renderLog(el: HTMLElement) {
    const file = this.plugin.logTarget(this.formFile)
    if (!file) {
      el.createEl('p', { text: 'No log yet.', cls: 'training-muted' })
      const b = el.createEl('button', { text: "Create today's log", cls: 'mod-cta training-wide' })
      b.onclick = () => this.plugin.createLog()
      return
    }
    this.formFile = file.path
    const rel = this.plugin.relative(file.path)!
    const sessions = logFormOf(await this.app.vault.read(file), rel)
    const head = el.createDiv('training-line-top')
    head.createDiv({ text: rel, cls: 'training-muted training-grow' })
    const open = head.createEl('button', { cls: 'clickable-icon', attr: { 'aria-label': 'Open the file' } })
    setIcon(open, 'file-text')
    open.onclick = () => this.app.workspace.getLeaf(false).openFile(file)
    // entries left for lines that now hold another exercise (the file was edited) are dropped
    const current = new Map(sessions.flatMap((x) => Array.from(x.lines)).map((l) => [`${file.path}:${l.line}`, l.name]))
    const drafts = this.plugin.settings.drafts
    const stale = Object.keys(drafts).filter((k) => k.startsWith(file.path + ':') && current.get(k) !== drafts[k].name)
    if (stale.length) { stale.forEach((k) => delete drafts[k]); this.plugin.saveSoon() }
    if (sessions.length === 0) { el.createEl('p', { text: 'No exercise lines in this log.', cls: 'training-muted' }); return }
    const s = sessions.find((x) => x.line === this.formSession) ?? sessions[sessions.length - 1]
    if (sessions.length > 1) {
      const pick = el.createEl('select', { cls: 'dropdown training-program' })
      for (const x of sessions) pick.createEl('option', { text: x.title, value: String(x.line) }).selected = x === s
      pick.onchange = () => { this.formSession = Number(pick.value); this.render() }
    }
    el.createDiv({ text: s.title, cls: 'training-title' })

    let lastGroup: string | null = null
    let block: HTMLElement | null = null
    for (const l of s.lines) {
      if (!block || !l.group || l.group !== lastGroup) block = el.createDiv('training-block')
      lastGroup = l.group || null
      this.formLine(block.createDiv('training-line'), file.path, l)
    }
    const save = el.createEl('button', { text: 'Save', cls: 'mod-cta training-wide' })
    save.onclick = () => this.saveForm(file, s.lines)
    el.createDiv({ text: 'Save writes what you did into the [ ] of each line: a set left empty is saved as not done (-). With nothing entered at all, the log stays as it is, a plan that does not count yet. Entries are kept until you save, even if Obsidian closes.', cls: 'training-muted training-small' })
  }

  private formLine(el: HTMLElement, path: string, l: FormLineView) {
    const key = `${path}:${l.line}`
    const draft = (): Draft => this.draftOf(path, l) ?? { name: l.name, load: l.load, values: Array.from(l.values) }
    const update = (f: (d: Draft) => void) => {
      const d = draft(); f(d)
      this.plugin.settings.drafts[key] = d
      this.plugin.saveSoon()
    }
    const top = el.createDiv('training-line-top')
    if (l.group) top.createSpan({ text: l.group, cls: 'training-group' })
    top.createSpan({ text: l.name, cls: 'training-name training-grow' })
    if (l.sets) top.createSpan({ text: l.sets, cls: 'training-muted' })
    if (this.draftOf(path, l)) top.createSpan({ text: 'unsaved', cls: 'training-pill' })

    const row = el.createDiv('training-sets')
    if (l.weighted) {
      const w = row.createEl('input', { type: 'text', cls: 'training-weight', attr: { inputmode: 'decimal', placeholder: 'kg', 'aria-label': `${l.name} weight` } })
      w.value = draft().load
      w.oninput = () => update((d) => { d.load = w.value })
      row.createSpan({ text: '×', cls: 'training-muted' })
    }
    const values = draft().values
    const inputs: HTMLInputElement[] = []
    values.forEach((v, i) => {
      const input = row.createEl('input', {
        type: 'text', cls: 'training-set',
        attr: { inputmode: l.numeric ? 'numeric' : 'text', placeholder: l.targets[i] ?? l.targets[l.targets.length - 1] ?? '', 'aria-label': `${l.name} set ${i + 1}` },
      })
      input.value = v
      input.oninput = () => update((d) => { d.values[i] = input.value })
      inputs.push(input)
    })
    if (l.open) {
      const add = row.createEl('button', { cls: 'clickable-icon', attr: { 'aria-label': 'Add a set' } })
      setIcon(add, 'plus')
      add.onclick = () => { update((d) => { d.values.push('') }); this.render() }
    }
    if (l.quick.some((q) => q)) {
      const fill = row.createEl('button', { cls: 'clickable-icon', attr: { 'aria-label': 'Fill empty sets with the target' } })
      setIcon(fill, 'check')
      fill.onclick = () => update((d) => {
        d.values = d.values.map((v, i) => v.trim() ? v : (l.quick[i] ?? ''))
        d.values.forEach((v, i) => { if (inputs[i]) inputs[i].value = v })
      })
    }
  }

  /**
   * Writes the session: every line gets what was entered, and a set left empty is a set not done. With nothing
   * entered in the whole session the file is left alone, so a log that was only created stays a plan.
   */
  private async saveForm(file: TFile, lines: FormLineView[]) {
    const entries = lines.map((l) => {
      const d = this.draftOf(file.path, l)
      return { l, load: d ? d.load : l.load, values: d ? d.values : Array.from(l.values) }
    })
    const clear = async () => {
      for (const l of lines) delete this.plugin.settings.drafts[`${file.path}:${l.line}`]
      await this.plugin.saveSettings()
    }
    if (!entries.some((e) => e.values.some((v) => v.trim()))) {
      await clear()
      new Notice('Nothing entered: the log stays as it is')
      await this.render()
      return
    }
    // lines are checked against the file as it is now: if it changed under the form, nothing is written
    const text = await this.app.vault.read(file)
    const result = fillLogText(text, this.plugin.relative(file.path)!, Int32Array.from(entries.map((e) => e.l.line)),
      entries.map((e) => e.l.name), entries.map((e) => e.load), entries.map((e) => e.values))
    if (result.text == null) { new Notice(result.error ?? 'Nothing was saved'); await this.render(); return }
    const changed = result.text !== text
    if (changed) await this.app.vault.modify(file, result.text)
    await clear() // only once the file is written, so a failed write keeps the entries
    new Notice(changed ? 'Saved' : 'Already saved')
    await this.render()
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
    const vs = this.plugin.settings.volume
    const today = this.plugin.today()
    const get = (end: string) => d.volume(end, vs.period, vs.length, vs.unit, vs.number, vs.all)
    if (!this.volumeEnd) {
      // the range ends today; with nothing logged in it, at the end of the last week with sets
      const last = d.lastVolumeWeek()
      this.volumeEnd = get(today).tags.length > 0 || !last ? today : moment(last).add(6, 'days').format('YYYY-MM-DD')
    }
    const end = this.volumeEnd
    const v = get(end)
    const save = async () => { await this.plugin.saveSettings(); this.render() }

    const head = el.createDiv('training-line-top')
    head.createDiv({ text: vs.all ? 'All sets per muscle' : 'Hard sets per muscle', cls: 'training-name training-grow' })
    if (vs.length > 0) {
      const shift = (n: number) => {
        const e = d.shiftVolumeEnd(end, vs.length, vs.unit, n)
        this.volumeEnd = e > today ? today : e
        this.render()
      }
      const prev = head.createEl('button', { cls: 'clickable-icon', attr: { 'aria-label': 'Earlier' } })
      setIcon(prev, 'chevron-left')
      prev.onclick = () => shift(-1)
      const next = head.createEl('button', { cls: 'clickable-icon', attr: { 'aria-label': 'Later' } })
      setIcon(next, 'chevron-right')
      next.disabled = end >= today
      next.onclick = () => shift(1)
    }
    el.createDiv({ text: v.periods.length ? `${v.describe} · ${v.periods[0]} to ${end}` : v.describe, cls: 'training-muted training-small' })

    // what to count: columns, range, end, number (kept in the settings; the app has the same choices)
    const controls = el.createDiv('training-controls')
    const select = (label: string, options: [string, string][], value: string, set: (v: string) => void) => {
      const box = controls.createEl('label', { text: label })
      const sel = box.createEl('select', { cls: 'dropdown' })
      for (const [val, text] of options) sel.createEl('option', { text, value: val }).selected = val === value
      sel.onchange = () => set(sel.value)
      return box
    }
    select('Columns', [['day', 'Daily'], ['week', 'Weekly'], ['month', 'Monthly']], vs.period, (x) => { vs.period = x; save() })
    const range = controls.createEl('label', { text: 'Last' })
    if (vs.length > 0) {
      const n = range.createEl('input', { type: 'number', value: String(vs.length), cls: 'training-set' })
      n.min = '1'; n.max = '365'
      n.onchange = () => { const x = Math.max(1, Math.min(365, parseInt(n.value) || 1)); vs.length = x; save() }
    }
    const unit = range.createEl('select', { cls: 'dropdown' })
    for (const [val, text] of [['day', 'days'], ['week', 'weeks'], ['month', 'months'], ['all', 'all (since the first log)']]) {
      unit.createEl('option', { text, value: val }).selected = vs.length === 0 ? val === 'all' : val === vs.unit
    }
    unit.onchange = () => {
      if (unit.value === 'all') vs.length = 0
      else { vs.unit = unit.value; if (vs.length === 0) vs.length = 8 }
      save()
    }
    const ending = controls.createEl('label', { text: 'Ending' })
    const date = ending.createEl('input', { type: 'date', value: end })
    date.max = today
    date.onchange = () => { if (date.value) { this.volumeEnd = date.value > today ? today : date.value; this.render() } }
    if (end < today) {
      const t = ending.createEl('button', { text: 'Today' })
      t.onclick = () => { this.volumeEnd = today; this.render() }
    }
    const one = vs.period
    select('Number', [['latest', `This ${one}`], ['average', 'Average'], ['total', 'Total']], vs.number, (x) => { vs.number = x; save() })
    select('Sets', [['hard', 'Hard sets'], ['all', 'All sets']], vs.all ? 'all' : 'hard', (x) => { vs.all = x === 'all'; save() })

    el.createDiv({
      text: vs.number === 'latest' ? `Highlighted: ${end >= today ? `this ${one}` : `the last ${one} of the range`}.`
        : `The last column is the ${vs.number === 'average' ? `average per ${one}` : 'total of the range'}.`
      + (vs.all ? ' Sets of nocount lines show as +N.' : ''),
      cls: 'training-muted training-small',
    })
    if (v.tags.length === 0) {
      el.createEl('p', {
        text: d.lastVolumeWeek() ? 'No tagged sets in this range.' : 'Nothing tagged yet. Add a muscle tag like #chest to an exercise in the program or the log to count its sets here.',
        cls: 'training-muted',
      })
    } else {
      const wrap = el.createDiv('training-scroll')
      const table = wrap.createEl('table', { cls: 'training-table' })
      const hr = table.createEl('tr')
      hr.createEl('th')
      const thisYear = moment().format('YYYY')
      for (const p of v.periods) {
        const m = moment(p)
        hr.createEl('th', { text: vs.period === 'month' ? m.format(p.startsWith(thisYear) ? 'MMM' : 'MMM YY') : m.format('D/M') })
      }
      hr.createEl('th', { text: vs.number === 'latest' ? '' : vs.number === 'average' ? 'Avg' : 'Total' })
      v.tags.forEach((tag, i) => {
        const tr = table.createEl('tr')
        tr.createEl('td', { text: tag, cls: 'training-tag' })
        Array.from(v.counts[i]).forEach((n, j) => {
          const e = vs.all ? v.easy[i][j] : 0
          const td = tr.createEl('td', { text: n || !e ? (n ? String(n) : '·') : '', cls: j === v.periods.length - 1 && vs.number === 'latest' ? 'training-current' : n || e ? '' : 'training-muted' })
          // nocount sets: after the hard sets, in the accent colour
          if (e) td.createSpan({ text: (n ? ' ' : '') + `+${e}`, cls: 'training-easy' })
        })
        if (vs.number !== 'latest') tr.createEl('td', { text: v.numbers[i], cls: 'training-current' })
      })
    }
    if (v.untagged.length) el.createDiv({ text: `No muscle tag: ${v.untagged.join(', ')}`, cls: 'training-muted training-small' })
  }

  /** Body measurements: one chart at a time (bodyweight, waist, …), the range, a few numbers and every entry. */
  private renderBody(el: HTMLElement, d: TrainingData) {
    const bs = this.plugin.settings.body
    const all = d.body()
    const log = el.createEl('button', { text: 'Log body measurements', cls: 'mod-cta training-wide' })
    log.onclick = () => this.plugin.logBody()
    if (all.length === 0) {
      el.createEl('p', { text: 'Nothing in the body log yet. Bodyweight, waist, arm and any other measurement you log show here as charts.', cls: 'training-muted' })
      return
    }
    const s = all.find((x) => x.name === bs.metric) ?? all[0]
    const save = async () => { await this.plugin.saveSettings(); this.render() }
    const controls = el.createDiv('training-controls')
    const select = (label: string, options: [string, string][], value: string, set: (v: string) => void) => {
      const sel = controls.createEl('label', { text: label }).createEl('select', { cls: 'dropdown' })
      for (const [val, text] of options) sel.createEl('option', { text, value: val }).selected = val === value
      sel.onchange = () => set(sel.value)
    }
    if (all.length > 1) select('Show', all.map((x) => [x.name, x.label] as [string, string]), s.name, (v) => { bs.metric = v; save() })
    select('Last', [['1', 'month'], ['3', '3 months'], ['6', '6 months'], ['12', 'year'], ['0', 'all']], String(bs.months), (v) => { bs.months = parseInt(v); save() })

    const from = bs.months > 0 ? moment(this.plugin.today()).subtract(bs.months, 'months').format('YYYY-MM-DD') : ''
    const pts: [string, number][] = []
    s.dates.forEach((date, i) => { if (date >= from) pts.push([date, s.values[i]]) })
    const lastDate = s.dates[s.dates.length - 1], lastValue = s.values[s.values.length - 1]
    const facts = [`latest ${withUnit(lastValue, s.unit)} (${lastDate})`]
    if (pts.length >= 2) facts.push(`change ${signed(pts[pts.length - 1][1] - pts[0][1])} since ${pts[0][0]}`)
    if (pts.length > 0) {
      const vals = pts.map((p) => p[1])
      facts.push(`low-high ${round2(Math.min(...vals))}-${round2(Math.max(...vals))}`, `${pts.length} entries`)
    }
    el.createDiv({ text: facts.join(' · '), cls: 'training-muted' })
    if (pts.length === 0) {
      el.createEl('p', { text: `Nothing logged in this range. The last ${s.label.toLowerCase()} is from ${lastDate}.`, cls: 'training-muted' })
      return
    }
    this.bodyChart(el, s, pts)
    for (let i = pts.length - 1; i >= 0; i--) {
      const top = el.createDiv('training-row').createDiv('training-line-top')
      top.createSpan({ text: pts[i][0], cls: 'training-grow' })
      if (i > 0) top.createSpan({ text: signed(pts[i][1] - pts[i - 1][1]), cls: 'training-muted' })
      top.createSpan({ text: withUnit(pts[i][1], s.unit), cls: 'training-name' })
    }
  }

  /**
   * One measurement over time: one series, so no legend. Dates are spaced by time, so a gap in logging
   * shows as a gap. Markers while there are few enough to tell apart; hover or tap to read a point.
   */
  private bodyChart(el: HTMLElement, s: BodySeriesView, pts: [string, number][]) {
    const box = el.createDiv('training-chart')
    box.createDiv({ text: s.label + (s.unit ? ` (${s.unit})` : ''), cls: 'training-small' })
    const caption = box.createDiv({ cls: 'training-muted training-small' })
    const vals = pts.map((p) => p[1])
    const lo = Math.min(...vals), hi = Math.max(...vals)
    const flat = hi - lo < 1e-6
    const day = (date: string) => Date.parse(date) / 86400000
    const d0 = day(pts[0][0]), span = Math.max(1, day(pts[pts.length - 1][0]) - d0)
    const W = 300, H = 120, P = 8
    const x = (i: number) => (pts.length === 1 ? W / 2 : P + ((W - 2 * P) * (day(pts[i][0]) - d0)) / span)
    const y = (v: number) => (flat ? H / 2 : P + (H - 2 * P) * (1 - (v - lo) / (hi - lo)))
    const svg = box.createSvg('svg', { attr: { viewBox: `0 0 ${W} ${H}`, class: 'training-svg' } })
    for (const g of flat ? [H / 2] : [P, H - P]) svg.createSvg('line', { attr: { x1: 0, x2: W, y1: g, y2: g, class: 'training-guide' } })
    svg.createSvg('polyline', { attr: { points: pts.map((p, i) => `${x(i)},${y(p[1])}`).join(' '), class: 'training-series' } })
    if (pts.length <= 40) pts.forEach((p, i) => svg.createSvg('circle', { attr: { cx: x(i), cy: y(p[1]), r: 3.5, class: 'training-point' } }))
    const ring = svg.createSvg('circle', { attr: { r: 6, class: 'training-ring' } })
    const dot = svg.createSvg('circle', { attr: { r: 3.5, class: 'training-point' } })
    const show = (i: number) => {
      caption.setText(`${pts[i][0]}: ${withUnit(pts[i][1], s.unit)}`)
      for (const c of [ring, dot]) { c.setAttr('cx', x(i)); c.setAttr('cy', y(pts[i][1])) }
    }
    // the nearest point to the pointer, in chart units
    const pick = (e: PointerEvent) => {
      const m = svg.getScreenCTM()
      if (!m) return
      const pt = svg.createSVGPoint()
      pt.x = e.clientX; pt.y = e.clientY
      const at = pt.matrixTransform(m.inverse()).x
      let best = 0
      pts.forEach((_, i) => { if (Math.abs(x(i) - at) < Math.abs(x(best) - at)) best = i })
      show(best)
    }
    svg.addEventListener('pointermove', pick)
    svg.addEventListener('pointerdown', pick)
    svg.addEventListener('pointerleave', () => show(pts.length - 1))
    show(pts.length - 1)
    const axis = box.createDiv('training-axis training-muted training-small')
    axis.createSpan({ text: pts[0][0] })
    axis.createSpan({ text: flat ? withUnit(hi, s.unit) : `${round2(lo)}-${round2(hi)}${s.unit ? ' ' + s.unit : ''}` })
    axis.createSpan({ text: pts.length > 1 ? pts[pts.length - 1][0] : '' })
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
    el.createDiv({ text: 'All sessions between two dates in one file. At the top: the next session, maxes and last weights as of the end date.', cls: 'training-muted training-small' })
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
    el.createDiv({ text: `Saved in ${this.plugin.vaultPath('generated')}/log-FROM-to-TO.md, replacing an older file for the same dates. The plugin never reads that folder, so nothing counts twice.`, cls: 'training-muted training-small' })
  }

  onClose() { this.contentEl.empty() }
}

const round2 = (v: number) => Math.round(v * 100) / 100
const withUnit = (v: number, unit: string) => `${round2(v)}${unit ? ' ' + unit : ''}`
/** "+0.4", "-1.2", "0". */
const signed = (v: number) => { const r = round2(v); return r > 0 ? `+${r}` : `${r}` }

/** Columns offered when adding a measurement, in the spec's order. */
const SUGGESTED = ['waist', 'hips', 'chest', 'neck', 'arm', 'thigh', 'calf', 'rhr', 'sleep']

/**
 * Today's body log: a field for bodyweight and for every measurement logged before, plus any new one.
 * Fields start empty with the last value as a hint, so nothing is logged again unless typed.
 */
class BodyModal extends Modal {
  private names: string[]
  private inputs = new Map<string, HTMLInputElement>()

  constructor(app: App, private series: BodySeriesView[], private onSave: (names: string[], values: number[]) => void) {
    super(app)
    this.names = ['bw', ...series.map((s) => s.name).filter((n) => n !== 'bw')]
  }

  onOpen() {
    this.titleEl.setText('Body log today')
    this.contentEl.addClass('training-view')
    this.draw()
  }

  private draw() {
    const typed = new Map([...this.inputs].map(([n, i]) => [n, i.value]))
    const el = this.contentEl
    el.empty()
    this.inputs.clear()
    const save = () => this.save()
    for (const n of this.names) {
      const s = this.series.find((x) => x.name === n)
      const unit = bodyUnitOf(n)
      const row = el.createDiv('training-body-field')
      row.createEl('label', { text: bodyLabelOf(n) + (unit ? ` (${unit})` : '') })
      const input = row.createEl('input', { type: 'number', cls: 'training-weight' })
      input.step = 'any'
      input.value = typed.get(n) ?? ''
      if (s && s.values.length) {
        const i = s.values.length - 1
        input.placeholder = String(round2(s.values[i]))
        row.createSpan({ text: `last ${withUnit(s.values[i], unit)}, ${s.dates[i]}`, cls: 'training-muted training-small' })
      }
      input.onkeydown = (e) => { if (e.key === 'Enter') save() }
      this.inputs.set(n, input)
    }
    const add = el.createDiv('training-controls')
    add.createSpan({ text: 'Add:', cls: 'training-muted' })
    const addName = (name: string) => {
      const n = name.trim().toLowerCase()
      if (!isBodyName(n)) { new Notice('One word: letters, then letters or digits'); return }
      if (!this.names.includes(n)) this.names.push(n)
      this.draw()
      this.inputs.get(n)?.focus()
    }
    for (const n of SUGGESTED.filter((x) => !this.names.includes(x))) {
      const b = add.createEl('button', { text: bodyLabelOf(n) })
      b.onclick = () => addName(n)
    }
    const other = add.createEl('input', { type: 'text', placeholder: 'other' })
    other.style.width = '7em'
    other.onkeydown = (e) => { if (e.key === 'Enter' && other.value.trim()) addName(other.value) }
    const b = el.createEl('button', { text: 'Save', cls: 'mod-cta training-wide' })
    b.onclick = save
    window.setTimeout(() => this.inputs.get('bw')?.focus(), 0)
  }

  private save() {
    const names: string[] = [], values: number[] = []
    for (const [n, input] of this.inputs) {
      const t = input.value.trim().replace(',', '.')
      if (!t) continue
      const v = parseFloat(t)
      const ok = n === 'bw' ? v >= 20 && v <= 400 : v > 0 && v < 100000
      if (!ok) { new Notice(`Check ${bodyLabelOf(n).toLowerCase()}`); input.focus(); return }
      names.push(n); values.push(v)
    }
    if (names.length === 0) { new Notice('Enter at least one value'); return }
    this.close()
    this.onSave(names, values)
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
    new Setting(el)
      .setName('Fill-in form')
      .setDesc("A Log tab with a weight field and a field per set, so you don't type the [ ] by hand. Create today's log opens the form instead of the file. Turn off to fill in the file yourself.")
      .addToggle((t) => t
        .setValue(this.plugin.settings.form)
        .onChange(async (v) => { this.plugin.settings.form = v; await this.plugin.saveSettings(); await this.plugin.reload() }))
  }
}
