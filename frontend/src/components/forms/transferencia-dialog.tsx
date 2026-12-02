"use client";

import { Controller, useForm, useWatch } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { z } from "zod";
import { addDays, parseISO } from "date-fns";
import { AlertTriangle, ArrowDown, CalendarClock } from "lucide-react";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Switch } from "@/components/ui/switch";
import { DatePicker } from "@/components/date-picker";
import { Field } from "@/components/field";
import { MoneyInput } from "@/components/money-input";
import { Spinner } from "@/components/spinner";
import { ContaSelect } from "@/components/forms/selects";
import { resolverMudancaDataLancamento, validarTransferenciaData } from "@/lib/domain-rules";
import { toIsoDate, today } from "@/lib/format";
import { useContas, useTransferir } from "@/lib/queries";

const schema = z
  .object({
    contaOrigemId: z.number({ message: "A conta de origem é obrigatória" }),
    contaDestinoId: z.number({ message: "A conta de destino é obrigatória" }),
    valor: z.number({ message: "O valor é obrigatório" }).positive("O valor deve ser maior que zero"),
    agendado: z.boolean(),
    data: z.string().min(1, "A data da transferência é obrigatória"),
    confirmarRetroativa: z.boolean(),
    descricao: z.string().max(200, "A descrição deve ter no máximo 200 caracteres").optional(),
  })
  .refine((data) => data.contaOrigemId !== data.contaDestinoId, {
    message: "A conta de destino deve ser diferente da origem",
    path: ["contaDestinoId"],
  })
  .superRefine((data, ctx) => {
    const validacao = validarTransferenciaData({
      data: data.data,
      agendado: data.agendado,
      confirmarRetroativa: data.confirmarRetroativa,
      hoje: today(),
    });
    if (!validacao.ok && validacao.mensagem) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        message: validacao.mensagem,
        path: [validacao.campo ?? "data"],
      });
    }
  });

type FormData = z.infer<typeof schema>;

interface TransferenciaDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  contaOrigemInicial?: number;
}

export function TransferenciaDialog({ open, onOpenChange, contaOrigemInicial }: TransferenciaDialogProps) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>Transferir entre contas</DialogTitle>
          <DialogDescription>
            Gera uma saída na origem e uma entrada no destino. Transferências não afetam os resultados.
          </DialogDescription>
        </DialogHeader>
        <TransferenciaForm contaOrigemInicial={contaOrigemInicial} onDone={() => onOpenChange(false)} />
      </DialogContent>
    </Dialog>
  );
}

function TransferenciaForm({ contaOrigemInicial, onDone }: { contaOrigemInicial?: number; onDone: () => void }) {
  const transferir = useTransferir();
  const { data: contas = [] } = useContas();
  const hoje = today();
  const amanhaDate = addDays(parseISO(hoje), 1);
  const amanhaIso = toIsoDate(amanhaDate);

  const {
    register,
    control,
    handleSubmit,
    setError,
    setValue,
    formState: { errors },
  } = useForm<FormData>({
    resolver: zodResolver(schema),
    defaultValues: {
      contaOrigemId: contaOrigemInicial,
      agendado: false,
      data: hoje,
      confirmarRetroativa: false,
      descricao: "",
    },
  });
  const origem = useWatch({ control, name: "contaOrigemId" });
  const agendado = useWatch({ control, name: "agendado" });
  const dataSelecionada = useWatch({ control, name: "data" });
  const ehRetroativa = !agendado && !!dataSelecionada && dataSelecionada < hoje;

  const onSubmit = handleSubmit((data) => {
    const descricao = data.descricao?.trim() || undefined;
    const nomeOrigem = contas.find((c) => c.idConta === data.contaOrigemId)?.nome ?? "";
    const nomeDestino = contas.find((c) => c.idConta === data.contaDestinoId)?.nome ?? "";
    const limite = Math.min(200, 255 - Math.max(" para ".length + nomeDestino.length, " de ".length + nomeOrigem.length));
    if (descricao && descricao.length > limite) {
      setError("descricao", { message: `Com estas contas, a descrição deve ter no máximo ${limite} caracteres` });
      return;
    }
    transferir.mutate(
      {
        contaOrigemId: data.contaOrigemId,
        contaDestinoId: data.contaDestinoId,
        valor: data.valor,
        data: data.data,
        descricao,
        agendado: data.agendado,
      },
      { onSuccess: onDone },
    );
  });

  return (
    <form onSubmit={onSubmit} className="grid gap-4" noValidate>
      <div className="relative grid gap-3 rounded-xl border bg-secondary/40 p-3">
        <Field label="De" htmlFor="transf-origem" error={errors.contaOrigemId?.message}>
          <Controller
            control={control}
            name="contaOrigemId"
            render={({ field }) => (
              <ContaSelect id="transf-origem" value={field.value} onChange={field.onChange} invalid={!!errors.contaOrigemId} placeholder="Conta de origem" />
            )}
          />
        </Field>
        <div className="flex justify-center">
          <span className="grid size-7 place-items-center rounded-full border bg-card text-muted-foreground shadow-sm">
            <ArrowDown className="size-3.5" />
          </span>
        </div>
        <Field label="Para" htmlFor="transf-destino" error={errors.contaDestinoId?.message}>
          <Controller
            control={control}
            name="contaDestinoId"
            render={({ field }) => (
              <ContaSelect
                id="transf-destino"
                value={field.value}
                onChange={field.onChange}
                invalid={!!errors.contaDestinoId}
                excluir={origem}
                placeholder="Conta de destino"
              />
            )}
          />
        </Field>
      </div>

      <Controller
        control={control}
        name="agendado"
        render={({ field }) => (
          <label
            htmlFor="transf-agendar"
            className="flex cursor-pointer items-center justify-between gap-3 rounded-xl border bg-card px-3.5 py-2.5 text-sm"
          >
            <div className="min-w-0">
              <p className="font-medium">Agendar para data futura</p>
              <p className="text-xs text-muted-foreground">
                {field.value
                  ? "A transferência ficará agendada e não alterará o saldo das contas até a data programada."
                  : "Executa imediatamente (data atual ou retroativa confirmada)."}
              </p>
            </div>
            <Switch
              id="transf-agendar"
              checked={field.value}
              onCheckedChange={(checked) => {
                field.onChange(checked);
                setValue("confirmarRetroativa", false, { shouldValidate: false });
                if (checked && (!dataSelecionada || dataSelecionada <= hoje)) {
                  setValue("data", amanhaIso, { shouldValidate: true });
                } else if (!checked && dataSelecionada && dataSelecionada > hoje) {
                  setValue("data", hoje, { shouldValidate: true });
                }
              }}
            />
          </label>
        )}
      />

      <div className="grid gap-4 sm:grid-cols-2">
        <Field label="Valor" htmlFor="transf-valor" error={errors.valor?.message}>
          <Controller
            control={control}
            name="valor"
            render={({ field }) => (
              <MoneyInput id="transf-valor" value={field.value} onChange={field.onChange} aria-invalid={!!errors.valor} />
            )}
          />
        </Field>
        <Field
          label={agendado ? "Data do agendamento" : "Data"}
          htmlFor="transf-data"
          error={errors.data?.message}
          hint={!agendado ? "Ao escolher uma data futura, o agendamento é ativado automaticamente" : undefined}
        >
          <Controller
            control={control}
            name="data"
            render={({ field }) => (
              <DatePicker
                id="transf-data"
                value={field.value || undefined}
                onChange={(v) => {
                  const res = resolverMudancaDataLancamento({
                    novaData: v,
                    agendadoAtual: agendado,
                    hoje,
                  });
                  field.onChange(res.data);
                  if (res.agendado !== agendado) {
                    setValue("agendado", res.agendado, { shouldValidate: true });
                  }
                  setValue("confirmarRetroativa", res.confirmarRetroativa, { shouldValidate: false });
                }}
                invalid={!!errors.data}
                minDate={agendado ? amanhaDate : undefined}
              />
            )}
          />
        </Field>
      </div>

      {agendado && (
        <div className="flex items-start gap-2.5 rounded-xl border border-alerta/25 bg-alerta-soft px-3.5 py-2.5 text-xs text-alerta">
          <CalendarClock className="mt-0.5 size-4 shrink-0" />
          <p>Transferência agendada: os saldos atuais das contas permanecem intactos até a data programada.</p>
        </div>
      )}

      {ehRetroativa && (
        <div className="grid gap-2 rounded-xl border border-alerta/30 bg-alerta-soft p-3 text-xs">
          <div className="flex items-start gap-2 text-alerta">
            <AlertTriangle className="mt-0.5 size-4 shrink-0" />
            <p>
              Você selecionou uma <strong>data retroativa</strong>. Esta transferência será contabilizada imediatamente nos saldos com a data informada.
            </p>
          </div>
          <Controller
            control={control}
            name="confirmarRetroativa"
            render={({ field }) => (
              <label htmlFor="transf-confirmar-retroativa" className="flex cursor-pointer items-center justify-between gap-2 rounded-lg bg-card/80 px-2.5 py-2 text-foreground">
                <span className="font-medium">Confirmo o lançamento com data retroativa</span>
                <Switch id="transf-confirmar-retroativa" checked={field.value} onCheckedChange={field.onChange} />
              </label>
            )}
          />
          {errors.confirmarRetroativa?.message && (
            <p className="text-xs text-destructive">{errors.confirmarRetroativa.message}</p>
          )}
        </div>
      )}

      <Field label="Descrição" htmlFor="transf-descricao" error={errors.descricao?.message}>
        <Input id="transf-descricao" placeholder="Opcional" {...register("descricao")} />
      </Field>
      <DialogFooter className="mt-2">
        <Button type="button" variant="outline" onClick={onDone}>
          Cancelar
        </Button>
        <Button type="submit" disabled={transferir.isPending}>
          {transferir.isPending && <Spinner className="size-4 text-current" />}
          {agendado ? "Agendar transferência" : "Transferir"}
        </Button>
      </DialogFooter>
    </form>
  );
}
