"use client";

import { useSyncExternalStore } from "react";
import { Spinner } from "@/components/spinner";
import { getServidorLentoSnapshot, subscribeServidorLento } from "@/lib/api";

export function SlowRequestBanner() {
  const lento = useSyncExternalStore(
    subscribeServidorLento,
    getServidorLentoSnapshot,
    () => false,
  );

  if (!lento) return null;

  return (
    <div
      role="status"
      aria-live="polite"
      className="fixed top-4 left-1/2 z-50 flex max-w-[calc(100vw-2rem)] -translate-x-1/2 items-center gap-2.5 rounded-full border bg-card/95 px-4 py-2 text-xs font-medium text-foreground shadow-lg backdrop-blur-md"
    >
      <Spinner className="size-3.5 shrink-0" />
      <span>
        Aguardando o servidor iniciar… No plano gratuito isso pode levar até 50s na primeira requisição.
      </span>
    </div>
  );
}
