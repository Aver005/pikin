const UNITS = ["Б", "КБ", "МБ", "ГБ"];

export function formatBytes(bytes: number): string {
  const power = bytes > 0 ? Math.min(Math.floor(Math.log10(bytes) / 3), UNITS.length - 1) : 0;
  const value = bytes / 1000 ** power;
  const digits = power > 0 && value < 10 ? 1 : 0;
  return `${value.toLocaleString("ru", { maximumFractionDigits: digits })} ${UNITS[power]}`;
}
