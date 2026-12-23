/** Отказ с понятным кодом. Всё остальное для клиента — 500 без подробностей. */
export class Fault extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    readonly details: Record<string, unknown> = {},
  ) {
    super(code);
  }
}
