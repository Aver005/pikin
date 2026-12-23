import { commands } from "@/shared/api";

import { useBoard } from "../lib/use-board";
import { useFilter } from "../lib/use-filter";
import { useOutgoing } from "../lib/use-outgoing";
import { BoardCell } from "./board-cell";
import { BoardFilter } from "./board-filter";
import { BoardTools } from "./board-tools";
import { DropHint } from "./drop-hint";
import { FlightNote } from "./flight-note";

export function BoardPage() {
  const { items, note, peeking, copy } = useBoard();
  const { current, shown, filters, choose, hasNews } = useFilter(items);
  const { hovering, flight, sendClipboard } = useOutgoing();
  const solid = items.length > 0 || peeking || hovering;

  return (
    <main
      data-solid={solid}
      data-peek={peeking}
      className="group/board @container relative h-full rounded-2xl border border-ink/15 transition-colors duration-400 data-[peek=true]:border-amber data-[solid=true]:bg-ground data-[solid=true]:not-data-[peek=true]:border-transparent"
    >
      {solid && shown.length === 0 && (
        <p
          key={current.id}
          className="grid h-full animate-land place-content-center text-sm text-dim"
        >
          {current.empty}
        </p>
      )}
      {shown.length > 0 && (
        <ul
          key={current.id}
          className="grid h-full grid-flow-row-dense grid-cols-[repeat(auto-fill,minmax(clamp(96px,28cqi,168px),1fr))] content-start gap-2 overflow-y-auto rounded-2xl p-2.5 pb-14 [scrollbar-width:none]"
        >
          {shown.map((item) => (
            <BoardCell
              key={item.id}
              item={item}
              note={note?.id === item.id ? note.text : null}
              onCopy={copy}
              onOpen={commands.openItem}
              onPin={commands.togglePin}
              onDrag={commands.dragItem}
            />
          ))}
        </ul>
      )}
      {!flight && (
        <div className="absolute inset-x-2 bottom-2 flex flex-wrap items-end justify-between gap-1.5">
          <BoardFilter filters={filters} active={current.id} hasNews={hasNews} onChoose={choose} />
          <BoardTools
            filled={items.length > 0}
            onSendClipboard={sendClipboard}
            onFolder={commands.openFolder}
            onClear={commands.clearBoard}
          />
        </div>
      )}
      {flight && <FlightNote flight={flight} />}
      {hovering && <DropHint />}
    </main>
  );
}
