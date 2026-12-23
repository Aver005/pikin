const rules = new Intl.PluralRules("ru");

/** plural(5, ["файл", "файла", "файлов"]) → «5 файлов» */
export function plural(count: number, [one, few, many]: [string, string, string]): string {
  const forms: Partial<Record<Intl.LDMLPluralRule, string>> = { one, few };
  return `${count.toLocaleString("ru")} ${forms[rules.select(count)] ?? many}`;
}
