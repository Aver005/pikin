import type { Filter, FilterId } from "../lib/filters";

interface BoardFilterProps {
  filters: Filter[];
  active: FilterId;
  hasNews: (id: FilterId) => boolean;
  onChoose: (id: FilterId) => void;
}

/** Прячется, пока показано всё. Включённый фильтр виден всегда: иначе непонятно, куда делись файлы. */
export function BoardFilter({ filters, active, hasNews, onChoose }: BoardFilterProps) {
  if (filters.length === 0) return <span />;

  return (
    <div
      role="radiogroup"
      aria-label="Что показывать"
      data-on={active !== "all"}
      className="flex rounded-xl bg-raised p-0.5 opacity-0 shadow-lg shadow-black/40 transition-opacity duration-200 group-hover/board:opacity-100 focus-within:opacity-100 data-[on=true]:opacity-100"
    >
      {filters.map(({ id, label, icon: Icon }) => (
        <button
          key={id}
          type="button"
          role="radio"
          aria-checked={id === active}
          aria-label={label}
          title={label}
          onClick={() => onChoose(id)}
          className="relative grid h-8 w-9 place-items-center rounded-[10px] text-dim transition-colors hover:text-ink aria-checked:bg-ink/13 aria-checked:text-ink"
        >
          <Icon className="size-4" />
          {hasNews(id) && <i className="absolute top-1 right-1 size-1.75 rounded-full bg-amber" />}
        </button>
      ))}
    </div>
  );
}
