"use client";

import { Controller, useForm, useWatch } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { z } from "zod";
import { addDays, parseISO } from "date-fns";
import { AlertTriangle, CalendarClock } from "lucide-react";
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
import { TipoToggle } from "@/components/tipo-toggle";
import { CategoriaSelect, ContaSelect } from "@/components/forms/selects";
import { useUsuarioId } from "@/lib/auth";
import { resolverMudancaDataLancamento, validarLancamentoData } from "@/lib/domain-rules";
import { toIsoDate, today } from "@/lib/format";
import { useRegistrarMovimentacao } from "@/lib/queries";

const schema = z
  .object({
    tipo: z.enum(["RECEITA", "DESPESA"], { message: "O tipo é obrigatório" }),
    descricao: z.string().trim().min(1, "A descrição é obrigatória").max(255, "A descrição deve ter no máximo 255 caracteres"),
    valor: z.number({ message: "O valor é obrigatório" }).positive("O valor deve ser maior que zero"),
    agendado: z.boolean(),
    data: z.string().min(1, "A data é obrigatória"),
    confirmarRetroativa: z.boolean(),
    contaId: z.number({ message: "A conta é obrigatória" }),
    categoriaId: z.number({ message: "A categoria é obrigatória" }),
  })
  .superRefine((data, ctx) => {
    const validacao = validarLancamentoData({
      data: data.data,
      agendado: data.agendado,
      confirmarRetroativa: data.confirmarRetroativa,
      hoje: today(),
      entidade: "movimentação",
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

interface MovimentacaoDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  contaInicial?: number;
}

export function MovimentacaoDialog({ open, onOpenChange, contaInicial }: MovimentacaoDialogProps) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-lg">
        <DialogHeader>
          <DialogTitle>Lançamento avulso</DialogTitle>
          <DialogDescription>
            Registra uma entrada ou saída imediata, ou agenda um lançamento avulso para data futura.
          </DialogDescription>
        </DialogHeader>
        <MovimentacaoForm contaInicial={contaInicial} onDone={() => onOpenChange(false)} />
      </DialogContent>
    </Dialog>
  );
}

function MovimentacaoForm({ contaInicial, onDone }: { contaInicial?: number; onDone: () => void }) {
  const usuarioId = useUsuarioId();
  const registrar = useRegistrarMovimentacao();
  const hoje = today();
  const amanhaDate = addDays(parseISO(hoje), 1);
  const amanhaIso = toIsoDate(amanhaDate);

  const {
    register,
    control,
    handleSubmit,
    setValue,
    formState: { errors },
  } = useForm<FormData>({
    resolver: zodResolver(schema),
    defaultValues: {
      tipo: "DESPESA",
      descricao: "",
      agendado: false,
      data: hoje,
      confirmarRetroativa: false,
      contaId: contaInicial,
    },
  });
  const tipo = useWatch({ control, name: "tipo" });
  const agendado = useWatch({ control, name: "agendado" });
  const dataSelecionada = useWatch({ control, name: "data" });
  const ehRetroativa = !agendado && !!dataSelecionada && dataSelecionada < hoje;

  const onSubmit = handleSubmit((data) => {
    registrar.mutate(
      {
        tipo: data.tipo,
        descricao: data.descricao,
        valor: data.valor,
        data: data.data,
        contaId: data.contaId,
        categoriaId: data.categoriaId,
        usuarioId,
        agendado: data.agendado,
      },
      { onSuccess: onDone },
    );
  });

  return (
    <form onSubmit={onSubmit} className="grid gap-4" noValidate>
      <Field label="Tipo" error={errors.tipo?.message}>
        <Controller
          control={control}
          name="tipo"
          render={({ field }) => (
            <TipoToggle
              value={field.value}
              labels={{ RECEITA: "Entrada", DESPESA: "Saída" }}
              onChange={(value) => {
                field.onChange(value);
                setValue("categoriaId", undefined as unknown as number);
              }}
            />
          )}
        />
      </Field>
      <Field label="Descrição" htmlFor="mov-descricao" error={errors.descricao?.message}>
        <Input id="mov-descricao" placeholder="Ex.: Café na padaria" aria-invalid={!!errors.descricao} {...register("descricao")} />
      </Field>

      <Controller
        control={control}
        name="agendado"
        render={({ field }) => (
          <label
            htmlFor="mov-agendar"
            className="flex cursor-pointer items-center justify-between gap-3 rounded-xl border bg-card px-3.5 py-2.5 text-sm"
          >
            <div className="min-w-0">
              <p className="font-medium">Agendar para data futura</p>
              <p className="text-xs text-muted-foreground">
                {field.value
                  ? "O lançamento ficará agendado e não alterará o saldo da conta nem a DRE realizada até a data programada."
                  : "Executa imediatamente (data atual ou retroativa confirmada)."}
              </p>
            </div>
            <Switch
              id="mov-agendar"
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
        <Field label="Valor" htmlFor="mov-valor" error={errors.valor?.message}>
          <Controller
            control={control}
            name="valor"
            render={({ field }) => (
              <MoneyInput id="mov-valor" value={field.value} onChange={field.onChange} aria-invalid={!!errors.valor} />
            )}
          />
        </Field>
        <Field
          label={agendado ? "Data do agendamento" : "Data"}
          htmlFor="mov-data"
          error={errors.data?.message}
          hint={!agendado ? "Ao escolher uma data futura, o agendamento é ativado automaticamente" : undefined}
        >
          <Controller
            control={control}
            name="data"
            render={({ field }) => (
              <DatePicker
                id="mov-data"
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
          <p>Lançamento agendado: o saldo da conta e a DRE realizada permanecem intactos até a data programada.</p>
        </div>
      )}

      {ehRetroativa && (
        <div className="grid gap-2 rounded-xl border border-alerta/30 bg-alerta-soft p-3 text-xs">
          <div className="flex items-start gap-2 text-alerta">
            <AlertTriangle className="mt-0.5 size-4 shrink-0" />
            <p>
              Você selecionou uma <strong>data retroativa</strong>. Este lançamento será contabilizado imediatamente no saldo com a data informada.
            </p>
          </div>
          <Controller
            control={control}
            name="confirmarRetroativa"
            render={({ field }) => (
              <label htmlFor="mov-confirmar-retroativa" className="flex cursor-pointer items-center justify-between gap-2 rounded-lg bg-card/80 px-2.5 py-2 text-foreground">
                <span className="font-medium">Confirmo o lançamento com data retroativa</span>
                <Switch id="mov-confirmar-retroativa" checked={field.value} onCheckedChange={field.onChange} />
              </label>
            )}
          />
          {errors.confirmarRetroativa?.message && (
            <p className="text-xs text-destructive">{errors.confirmarRetroativa.message}</p>
          )}
        </div>
      )}

      <div className="grid gap-4 sm:grid-cols-2">
        <Field label="Conta" htmlFor="mov-conta" error={errors.contaId?.message}>
          <Controller
            control={control}
            name="contaId"
            render={({ field }) => (
              <ContaSelect id="mov-conta" value={field.value} onChange={field.onChange} invalid={!!errors.contaId} />
            )}
          />
        </Field>
        <Field label="Categoria" htmlFor="mov-categoria" error={errors.categoriaId?.message}>
          <Controller
            control={control}
            name="categoriaId"
            render={({ field }) => (
              <CategoriaSelect id="mov-categoria" tipo={tipo} value={field.value} onChange={field.onChange} invalid={!!errors.categoriaId} />
            )}
          />
        </Field>
      </div>
      <DialogFooter className="mt-2">
        <Button type="button" variant="outline" onClick={onDone}>
          Cancelar
        </Button>
        <Button type="submit" disabled={registrar.isPending}>
          {registrar.isPending && <Spinner className="size-4 text-current" />}
          {agendado ? "Agendar lançamento" : "Registrar lançamento"}
        </Button>
      </DialogFooter>
    </form>
  );
}
