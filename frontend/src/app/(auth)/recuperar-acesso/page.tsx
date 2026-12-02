"use client";

import { Suspense, useState } from "react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { z } from "zod";
import { ArrowLeft, CheckCircle2, Mail, MailSearch } from "lucide-react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { Field } from "@/components/field";
import { Spinner } from "@/components/spinner";
import { normalizarCodigoRecuperacao, validarCodigoRecuperacao } from "@/lib/domain-rules";
import { useRedefinirSenha, useSolicitarRecuperacaoSenha } from "@/lib/queries";

const solicitarSchema = z.object({
  email: z.string().trim().min(1, "O e-mail é obrigatório").email("O e-mail deve ser válido"),
});

const redefinirSchema = z
  .object({
    email: z.string().trim().min(1, "O e-mail é obrigatório").email("O e-mail deve ser válido"),
    codigo: z
      .string()
      .trim()
      .refine(validarCodigoRecuperacao, "O código de verificação deve ter 6 dígitos numéricos"),
    novaSenha: z
      .string()
      .min(6, "A nova senha deve ter entre 6 e 255 caracteres")
      .max(255, "A nova senha deve ter entre 6 e 255 caracteres"),
    confirmarSenha: z.string().min(1, "Confirme a nova senha"),
  })
  .refine((data) => data.novaSenha === data.confirmarSenha, {
    message: "As senhas não conferem",
    path: ["confirmarSenha"],
  });

type SolicitarFormData = z.infer<typeof solicitarSchema>;
type RedefinirFormData = z.infer<typeof redefinirSchema>;

export default function RecuperarAcessoPage() {
  return (
    <Suspense
      fallback={
        <div className="grid place-items-center py-16">
          <Spinner />
        </div>
      }
    >
      <RecuperarAcessoContent />
    </Suspense>
  );
}

function RecuperarAcessoContent() {
  const router = useRouter();
  const searchParams = useSearchParams();
  const abaInicial = searchParams.get("aba") === "email" ? "email" : "senha";

  const [aba, setAba] = useState(abaInicial);
  const [mensagemSolicitacao, setMensagemSolicitacao] = useState<string | null>(null);
  const [mostrarRedefinicao, setMostrarRedefinicao] = useState(false);

  const solicitar = useSolicitarRecuperacaoSenha();
  const redefinir = useRedefinirSenha();

  const formSolicitar = useForm<SolicitarFormData>({
    resolver: zodResolver(solicitarSchema),
  });

  const formRedefinir = useForm<RedefinirFormData>({
    resolver: zodResolver(redefinirSchema),
    defaultValues: { email: "", codigo: "", novaSenha: "", confirmarSenha: "" },
  });

  const codigoRegistration = formRedefinir.register("codigo");

  const onSolicitar = formSolicitar.handleSubmit(async ({ email }) => {
    const emailLimpo = email.trim();
    const res = await solicitar.mutateAsync({ email: emailLimpo });
    setMensagemSolicitacao(res.mensagem);
    formRedefinir.setValue("email", emailLimpo, { shouldValidate: false });
    setMostrarRedefinicao(true);
  });

  const onRedefinir = formRedefinir.handleSubmit(async ({ email, codigo, novaSenha }) => {
    const res = await redefinir.mutateAsync({
      email: email.trim(),
      codigo: codigo.trim(),
      novaSenha,
    });
    toast.success("Senha atualizada", { description: res.mensagem });
    router.replace("/entrar");
  });

  return (
    <div>
      <Link
        href="/entrar"
        className="mb-6 inline-flex items-center gap-1.5 text-sm font-medium text-muted-foreground transition-colors hover:text-foreground"
      >
        <ArrowLeft className="size-4" />
        Voltar para o login
      </Link>

      <h1 className="text-2xl font-semibold tracking-tight">Recuperar acesso</h1>
      <p className="mt-1.5 text-sm text-muted-foreground">
        Receba um código de verificação por e-mail ou veja como localizar o endereço usado no cadastro.
      </p>

      <Tabs value={aba} onValueChange={setAba} className="mt-6">
        <TabsList className="grid w-full grid-cols-2">
          <TabsTrigger value="senha">Recuperar senha</TabsTrigger>
          <TabsTrigger value="email">Esqueci meu e-mail</TabsTrigger>
        </TabsList>

        <TabsContent value="senha" className="mt-5 grid gap-5">
          <form onSubmit={onSolicitar} className="grid gap-4" noValidate>
            <Field label="E-mail cadastrado" htmlFor="rec-email" error={formSolicitar.formState.errors.email?.message}>
              <Input
                id="rec-email"
                type="email"
                autoComplete="email"
                placeholder="voce@exemplo.com"
                aria-invalid={!!formSolicitar.formState.errors.email}
                {...formSolicitar.register("email")}
              />
            </Field>
            <Button type="submit" className="w-full" disabled={solicitar.isPending}>
              {solicitar.isPending ? <Spinner className="size-4 text-current" /> : <Mail className="size-4" />}
              Enviar código por e-mail
            </Button>
          </form>

          {mensagemSolicitacao && (
            <div className="flex items-start gap-2.5 rounded-xl border bg-secondary/50 p-3.5 text-xs text-foreground">
              <CheckCircle2 className="mt-0.5 size-4 shrink-0 text-receita" />
              <div className="grid gap-1">
                <p className="font-medium">{mensagemSolicitacao}</p>
                <p className="text-muted-foreground">
                  Verifique sua caixa de entrada e a pasta de spam. O código de 6 dígitos é válido por 15 minutos.
                </p>
              </div>
            </div>
          )}

          {!mostrarRedefinicao ? (
            <button
              type="button"
              onClick={() => setMostrarRedefinicao(true)}
              className="text-left text-xs font-medium text-muted-foreground underline-offset-4 hover:text-foreground hover:underline"
            >
              Já possui um código? Informar código e nova senha
            </button>
          ) : (
            <form onSubmit={onRedefinir} className="grid gap-4 rounded-xl border bg-card p-4" noValidate>
              <p className="text-sm font-medium">Redefinir senha com código</p>
              <Field label="E-mail cadastrado" htmlFor="rec-confirm-email" error={formRedefinir.formState.errors.email?.message}>
                <Input
                  id="rec-confirm-email"
                  type="email"
                  autoComplete="email"
                  placeholder="voce@exemplo.com"
                  aria-invalid={!!formRedefinir.formState.errors.email}
                  {...formRedefinir.register("email")}
                />
              </Field>
              <Field
                label="Código de verificação (6 dígitos)"
                htmlFor="rec-codigo"
                error={formRedefinir.formState.errors.codigo?.message}
              >
                <Input
                  id="rec-codigo"
                  type="text"
                  inputMode="numeric"
                  autoComplete="one-time-code"
                  maxLength={6}
                  placeholder="000000"
                  className="text-center font-mono text-base tracking-[0.35em]"
                  aria-invalid={!!formRedefinir.formState.errors.codigo}
                  {...codigoRegistration}
                  onChange={(e) => {
                    e.target.value = normalizarCodigoRecuperacao(e.target.value);
                    void codigoRegistration.onChange(e);
                  }}
                />
              </Field>
              <Field label="Nova senha" htmlFor="rec-nova-senha" error={formRedefinir.formState.errors.novaSenha?.message} hint="Mínimo de 6 caracteres">
                <Input
                  id="rec-nova-senha"
                  type="password"
                  autoComplete="new-password"
                  aria-invalid={!!formRedefinir.formState.errors.novaSenha}
                  {...formRedefinir.register("novaSenha")}
                />
              </Field>
              <Field label="Confirmar nova senha" htmlFor="rec-confirmar-senha" error={formRedefinir.formState.errors.confirmarSenha?.message}>
                <Input
                  id="rec-confirmar-senha"
                  type="password"
                  autoComplete="new-password"
                  aria-invalid={!!formRedefinir.formState.errors.confirmarSenha}
                  {...formRedefinir.register("confirmarSenha")}
                />
              </Field>
              <Button type="submit" disabled={redefinir.isPending}>
                {redefinir.isPending && <Spinner className="size-4 text-current" />}
                Salvar nova senha
              </Button>
            </form>
          )}
        </TabsContent>

        <TabsContent value="email" className="mt-5 grid gap-4">
          <div className="grid gap-3 rounded-xl border bg-secondary/40 p-4 text-sm">
            <div className="flex items-center gap-2 font-medium">
              <MailSearch className="size-4 text-muted-foreground" />
              Como recuperar seu e-mail cadastrado
            </div>
            <p className="text-xs leading-relaxed text-muted-foreground">
              Por segurança e privacidade, a plataforma não exibe nem confirma endereços de e-mail cadastrados em consultas públicas.
            </p>
            <ul className="grid list-disc gap-1.5 pl-4 text-xs text-muted-foreground">
              <li>Verifique as caixas de entrada e spam dos seus e-mails pessoais ou acadêmicos por mensagens anteriores do sistema.</li>
              <li>Use a aba <strong>Recuperar senha</strong> com os endereços que você costuma utilizar: somente o e-mail realmente ativo receberá o código de verificação por e-mail.</li>
              <li>Se o problema persistir, solicite verificação administrativa ao responsável pela instância com um documento de identificação da conta.</li>
            </ul>
            <div className="flex flex-wrap gap-2 pt-1">
              <Button type="button" variant="outline" size="sm" onClick={() => setAba("senha")}>
                Ir para recuperação de senha
              </Button>
              <Button type="button" variant="ghost" size="sm" asChild>
                <Link href="/cadastro">Criar novo cadastro</Link>
              </Button>
            </div>
          </div>
        </TabsContent>
      </Tabs>
    </div>
  );
}
