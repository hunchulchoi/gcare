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
