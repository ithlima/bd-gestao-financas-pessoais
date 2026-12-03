import type { ErroResponse } from "@/lib/types";

const BASE_URL = "/api/v1";
const TOKEN_KEY = "financas.token";
export const UNAUTHORIZED_EVENT = "financas:nao-autorizado";
export const REQUEST_TIMEOUT_MS = 55_000;
export const SLOW_REQUEST_THRESHOLD_MS = 4_000;
const HEALTH_WARMUP_INTERVAL_MS = 60_000;

const requisicoesLentas = new Set<number>();
const ouvintesLentidao = new Set<() => void>();
let proximoIdRequisicao = 1;
let ultimoWarmupEm = 0;

function notificarOuvintesLentidao() {
  ouvintesLentidao.forEach((ouvinte) => ouvinte());
}

export function subscribeServidorLento(listener: () => void): () => void {
  ouvintesLentidao.add(listener);
  return () => {
    ouvintesLentidao.delete(listener);
  };
}

export function getServidorLentoSnapshot(): boolean {
  return requisicoesLentas.size > 0;
}

export function aquecerServidor(): void {
  if (typeof window === "undefined") return;
  const agora = Date.now();
  if (agora - ultimoWarmupEm < HEALTH_WARMUP_INTERVAL_MS) return;
  ultimoWarmupEm = agora;
  fetch(`${BASE_URL}/health`, { method: "GET", cache: "no-store" }).catch(() => {});
}

export class ApiError extends Error {
  status: number;
  titulo: string;
  detalhes: string[];

  constructor(status: number, titulo: string, mensagem: string, detalhes: string[] = []) {
    super(mensagem);
    this.status = status;
    this.titulo = titulo;
    this.detalhes = detalhes;
  }
}

export function getToken(): string | null {
  if (typeof window === "undefined") return null;
  try {
    return window.localStorage.getItem(TOKEN_KEY);
  } catch {
    return null;
  }
}

export function setToken(token: string | null) {
  try {
    if (token) window.localStorage.setItem(TOKEN_KEY, token);
    else window.localStorage.removeItem(TOKEN_KEY);
  } catch {}
}

type Params = Record<string, string | number | boolean | null | undefined>;

interface RequestOptions {
  method?: "GET" | "POST" | "PUT" | "DELETE";
  body?: unknown;
  params?: Params;
  timeoutMs?: number;
}

function buildUrl(path: string, params?: Params) {
  const search = new URLSearchParams();
  if (params) {
    for (const [key, value] of Object.entries(params)) {
      if (value !== undefined && value !== null && value !== "") {
        search.set(key, String(value));
      }
    }
  }
  const query = search.toString();
  return `${BASE_URL}${path}${query ? `?${query}` : ""}`;
}

async function parseError(response: Response): Promise<ApiError> {
  try {
    const data = (await response.json()) as Partial<ErroResponse>;
    return new ApiError(
      response.status,
      data.erro ?? "Erro",
      data.mensagem ?? "Não foi possível concluir a operação.",
      data.detalhes ?? [],
    );
  } catch {
    if (response.status === 502 || response.status === 503 || response.status === 504) {
      return new ApiError(
        response.status,
        "Servidor iniciando",
        "A API está iniciando ou temporariamente indisponível. Aguarde alguns instantes e tente novamente.",
      );
    }
    if (response.status >= 500) {
      return new ApiError(
        response.status,
        "Servidor indisponível",
        "Não foi possível se comunicar com a API. Verifique se o back-end está em execução.",
      );
    }
    return new ApiError(response.status, "Erro", "Não foi possível concluir a operação.");
  }
}

export async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const token = getToken();
  const headers: Record<string, string> = { Accept: "application/json" };
  if (options.body !== undefined) headers["Content-Type"] = "application/json";
  if (token) headers.Authorization = `Bearer ${token}`;

  const reqId = proximoIdRequisicao++;
  const timeoutMs = options.timeoutMs ?? REQUEST_TIMEOUT_MS;
  const controller = new AbortController();
  const timeoutTimer = setTimeout(() => controller.abort(), timeoutMs);
  const slowTimer = setTimeout(() => {
    const estavaVazio = requisicoesLentas.size === 0;
    requisicoesLentas.add(reqId);
    if (estavaVazio) {
      notificarOuvintesLentidao();
    }
  }, SLOW_REQUEST_THRESHOLD_MS);

  let response: Response;
  try {
    response = await fetch(buildUrl(path, options.params), {
      method: options.method ?? "GET",
      headers,
      body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
      signal: controller.signal,
    });
  } catch {
    if (controller.signal.aborted) {
      throw new ApiError(
        408,
        "Tempo limite excedido",
        "O servidor demorou mais que o esperado para responder. Ele pode estar iniciando — tente novamente em alguns segundos.",
      );
    }
    throw new ApiError(
      0,
      "Sem conexão",
      "Não foi possível se comunicar com a API. Verifique se o back-end está em execução.",
    );
  } finally {
    clearTimeout(timeoutTimer);
    clearTimeout(slowTimer);
    if (requisicoesLentas.delete(reqId) && requisicoesLentas.size === 0) {
      notificarOuvintesLentidao();
    }
  }

  if (!response.ok) {
    const error = await parseError(response);
    if (token && response.status === 401) {
      window.dispatchEvent(new Event(UNAUTHORIZED_EVENT));
    }
    throw error;
  }

  if (response.status === 204) return undefined as T;
  const text = await response.text();
  return (text ? JSON.parse(text) : undefined) as T;
}
