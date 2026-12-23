import { useState } from "react";

import type { BoardItem } from "@/shared/api";

import { filterById, usefulFilters, type FilterId } from "./filters";

const KEY = "board-filter";

/** Выбор переживает перезапуск. Пропущенное за фильтром отмечаем точкой, а не показываем насильно. */
export function useFilter(items: BoardItem[]) {
  const [active, setActive] = useState<FilterId>(
    () => filterById((localStorage.getItem(KEY) ?? "all") as FilterId).id,
  );
  const [seenAt, setSeenAt] = useState(() => Date.now());

  const choose = (id: FilterId) => {
    localStorage.setItem(KEY, id);
    setActive(id);
    setSeenAt(Date.now());
  };
  const current = filterById(active);
  const missed = items.filter((item) => !current.fits(item) && item.receivedAt > seenAt);

  return {
    current,
    choose,
    shown: items.filter(current.fits),
    filters: usefulFilters(items, active),
    hasNews: (id: FilterId) => id !== "all" && missed.some(filterById(id).fits),
  };
}
