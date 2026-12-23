import type { ReactNode } from "react";

interface TextButtonProps {
  disabled?: boolean;
  onClick: () => void;
  children: ReactNode;
}

export function TextButton({ disabled = false, onClick, children }: TextButtonProps) {
  return (
    <button
      type="button"
      disabled={disabled}
      onClick={onClick}
      className="text-sm font-medium text-amber underline-offset-4 hover:underline disabled:opacity-60"
    >
      {children}
    </button>
  );
}
