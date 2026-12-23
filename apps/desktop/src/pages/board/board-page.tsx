import { commands } from "@/shared/api";

import { BoardCell } from "./board-cell";
import { BoardTools } from "./board-tools";
import { useBoard } from "./use-board";

export function BoardPage() {
  const { items, note, copy } = useBoard();
  const filled = items.length > 0;

  return (
    <main
      data-filled={filled}
      className="group/board relative h-full rounded-2xl border border-ink/15 transition-colors duration-400 data-[filled=true]:border-transparent data-[filled=true]:bg-ground"
    >
      {filled && (
        <>
          <ul className="grid h-full grid-cols-[repeat(auto-fill,minmax(96px,1fr))] content-start gap-2 overflow-y-auto rounded-2xl p-2.5 [scrollbar-width:none]">
            {items.map((item) => (
              <BoardCell
                key={item.id}
                item={item}
                note={note?.id === item.id ? note.text : null}
                onCopy={copy}
                onOpen={commands.openItem}
              />
            ))}
          </ul>
          <BoardTools onFolder={commands.openFolder} onClear={commands.clearBoard} />
        </>
      )}
    </main>
  );
}
