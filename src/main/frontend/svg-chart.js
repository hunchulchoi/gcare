/**
 * Small inline SVG horizontal bar chart (ICARE-45). Colors come only from CSS classes, so KRDS tokens stay in site.css.
 * The model is pure data so it can be tested without a DOM; renderBarChart turns it into an accessible role="img" SVG.
 */
const SVG_NS = 'http://www.w3.org/2000/svg';
const WIDTH = 360, LABEL_HEIGHT = 20, BAR_HEIGHT = 16, BAR_GAP = 4, ROW_GAP = 14, VALUE_ROOM = 84;
const MAX_BAR_WIDTH = WIDTH - VALUE_ROOM;

/** Separates rows whose every series value is zero from the rest; the caller reports the omitted count. */
export function splitZeroRows(items, series) {
  const shown = items.filter(item => series.some(s => (Number(item[s.field]) || 0) > 0));
  return { shown, omitted: items.length - shown.length };
}

export function barChartModel({ items, series, format, title }) {
  const max = Math.max(0, ...items.flatMap(item => series.map(s => Number(item[s.field]) || 0)));
  let y = 0;
  const rows = items.map(item => {
    const labelY = y + 14;
    const bars = series.map((s, index) => {
      const value = Number(item[s.field]) || 0;
      return {
        name: s.name, className: s.className, value, valueLabel: format(value),
        width: max > 0 ? (value / max) * MAX_BAR_WIDTH : 0, y: y + LABEL_HEIGHT + index * (BAR_HEIGHT + BAR_GAP),
      };
    });
    y += LABEL_HEIGHT + series.length * (BAR_HEIGHT + BAR_GAP) + ROW_GAP;
    return { label: item.label, labelY, bars };
  });
  const detail = rows.map(row => `${row.label}: ${row.bars.map(bar => `${bar.name} ${bar.valueLabel}`).join(', ')}`).join('. ');
  return { rows, width: WIDTH, height: Math.max(y - ROW_GAP, 0), maxBarWidth: MAX_BAR_WIDTH, summary: `${title}. ${detail}` };
}

export function renderBarChart(doc, options) {
  const model = barChartModel(options);
  if (!model.rows.length) {
    const empty = doc.createElement('p');
    empty.setAttribute('class', 'chart-empty');
    empty.textContent = '표시할 데이터가 없습니다.';
    return empty;
  }
  const el = (tag, attributes, text) => {
    const node = doc.createElementNS(SVG_NS, tag);
    for (const [name, value] of Object.entries(attributes || {})) node.setAttribute(name, String(value));
    if (text != null) node.textContent = text;
    return node;
  };
  const svg = el('svg', { viewBox: `0 0 ${model.width} ${model.height}`, role: 'img', 'aria-label': model.summary, class: 'chart-svg', preserveAspectRatio: 'xMinYMin meet' });
  svg.append(el('title', {}, model.summary));
  for (const row of model.rows) {
    svg.append(el('text', { x: 0, y: row.labelY, class: 'chart-label' }, row.label));
    for (const bar of row.bars) {
      svg.append(el('rect', { x: 0, y: bar.y, width: bar.width, height: BAR_HEIGHT, rx: 2, class: `chart-bar ${bar.className}` }));
      svg.append(el('text', { x: bar.width + 6, y: bar.y + BAR_HEIGHT - 4, class: 'chart-value' }, bar.valueLabel));
    }
  }
  return svg;
}
