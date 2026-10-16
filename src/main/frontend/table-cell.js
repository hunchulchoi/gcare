/**
 * Plain text of a TanStack table cell. Column definitions describe their display format in `meta.format`
 * (value => text). TanStack core installs its own default cell renderer on every column, which needs a cell
 * context, so modules must never call a column's cell renderer with a raw value.
 */
export function cellText(cell) {
  return columnText(cell.column, cell.getValue());
}

export function columnText(column, value) {
  const format = column.columnDef.meta?.format;
  if (format) return format(value);
  return value == null || value === '' ? '-' : String(value);
}

const UUID = /\b([0-9a-f]{8})-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b/gi;

/** Short table form of an identifier: each UUID (also inside a composite key) becomes its first 8 characters, other text is unchanged, '-' when empty. */
export function shortId(value) {
  if (value == null || value === '') return '-';
  return String(value).replace(UUID, '$1');
}

/** Compact table timestamp `YYYY-MM-DD HH:mm` (24h, Asia/Seoul) for epoch millis, ISO strings or Dates; '-' when empty or invalid. */
export function compactTime(value) {
  if (value == null || value === '') return '-';
  const date = new Date(typeof value === 'string' && /^\d+$/.test(value) ? Number(value) : value);
  if (Number.isNaN(date.getTime())) return '-';
  const p = Object.fromEntries(new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Asia/Seoul', hourCycle: 'h23', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit',
  }).formatToParts(date).map(part => [part.type, part.value]));
  return `${p.year}-${p.month}-${p.day} ${p.hour}:${p.minute}`;
}

/** Administrator label of a person: "name (id)", just the id when no name is known, '-' when both are empty. */
export function personText(name, id) {
  const n = typeof name === 'string' ? name.trim() : '';
  const i = id == null ? '' : String(id);
  if (n && i) return `${n} (${i})`;
  return n || i || '-';
}

/** Human readable file size such as "84 KB" or "1.2 MB"; '-' for missing values. */
export function fileSize(bytes) {
  if (bytes == null || bytes === '' || !Number.isFinite(Number(bytes))) return '-';
  const n = Number(bytes);
  if (n < 1024) return `${n} B`;
  const fixed = (v, unit) => `${v >= 10 || Number.isInteger(v) ? Math.round(v) : v.toFixed(1)} ${unit}`;
  if (n < 1024 * 1024) return fixed(n / 1024, 'KB');
  if (n < 1024 * 1024 * 1024) return fixed(n / 1024 / 1024, 'MB');
  return fixed(n / 1024 / 1024 / 1024, 'GB');
}

/** Sets a cell's text and presentation class by kind: 'id' (short, full value in title), 'time' or 'num'. */
export function setCell(td, kind, value) {
  if (kind === 'id') {
    td.className = 'cell-id';
    td.textContent = shortId(value);
    if (value != null && value !== '') td.title = String(value);
  } else if (kind === 'time') {
    td.className = 'cell-date';
    td.textContent = compactTime(value);
  } else if (kind === 'date') {
    td.className = 'cell-date';
    td.textContent = value == null || value === '' ? '-' : String(value);
  } else {
    if (kind === 'num') td.className = 'cell-num';
    td.textContent = value == null || value === '' ? '-' : String(value);
  }
  return td;
}

/** Fills a table cell from a TanStack cell, honoring `meta.kind` ('id' | 'time' | 'num') for presentation. */
export function fillCell(td, cell) {
  return fillColumnCell(td, cell.column, cell.getValue());
}

export function fillColumnCell(td, column, value) {
  const kind = column.columnDef.meta?.kind;
  if (kind === 'id') return setCell(td, 'id', value);
  td.textContent = columnText(column, value);
  if (kind === 'time') td.className = 'cell-date';
  else if (kind === 'num') td.className = 'cell-num';
  return td;
}

/** Category label for tables: the name leads, the code is only a fallback when the name is missing. */
export function categoryText(name, code) {
  return name || code || '-';
}
