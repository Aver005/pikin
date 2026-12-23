import { FolderOpenIcon, SmartphoneIcon, Trash2Icon, type LucideIcon } from "lucide-react";

interface BoardToolsProps {
  filled: boolean;
  onSendClipboard: () => void;
  onFolder: () => void;
  onClear: () => void;
}

export function BoardTools({ filled, onSendClipboard, onFolder, onClear }: BoardToolsProps) {
  return (
    <div className="ml-auto flex rounded-xl bg-raised opacity-0 shadow-lg shadow-black/40 transition-opacity duration-200 group-hover/board:opacity-100 focus-within:opacity-100">
      <Tool icon={SmartphoneIcon} label="Отправить буфер на телефон" onClick={onSendClipboard} />
      <Tool icon={FolderOpenIcon} label="Открыть папку" onClick={onFolder} />
      {filled && (
        <Tool icon={Trash2Icon} label="Очистить доску, файлы останутся" onClick={onClear} />
      )}
    </div>
  );
}

interface ToolProps {
  icon: LucideIcon;
  label: string;
  onClick: () => void;
}

function Tool({ icon: Icon, label, onClick }: ToolProps) {
  return (
    <button
      type="button"
      title={label}
      aria-label={label}
      onClick={onClick}
      className="grid h-9 w-9.5 place-items-center text-dim transition-colors hover:text-ink"
    >
      <Icon className="size-4.5" />
    </button>
  );
}
