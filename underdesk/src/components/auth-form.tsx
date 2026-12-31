"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { ErrorNote } from "@/components/ui";
import { api, messageOf } from "@/lib/client";

export function AuthForm({ mode }: { mode: "sign-in" | "sign-up" }) {
  const router = useRouter();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const creating = mode === "sign-up";

  return (
    <form
      className="grid w-full max-w-sm gap-5"
      noValidate
      onSubmit={async (event) => {
        event.preventDefault();
        const data = Object.fromEntries(new FormData(event.currentTarget));
        setBusy(true);
        setError("");
        try {
          await api("POST", `/api/auth/${mode}`, data);
          router.replace("/chat");
          router.refresh();
        } catch (e) {
          setError(messageOf(e));
          setBusy(false);
        }
      }}
    >
      <h2 className="text-2xl font-bold">{creating ? "Create your account" : "Sign in"}</h2>
      {creating && (
        <label className="grid gap-1.5 font-medium">
          Name
          <input name="name" className="field font-normal" autoComplete="name" />
        </label>
      )}
      <label className="grid gap-1.5 font-medium">
        Email
        <input name="email" type="email" className="field font-normal" autoComplete="email" />
      </label>
      <label className="grid gap-1.5 font-medium">
        Password
        <input
          name="password"
          type="password"
          className="field font-normal"
          autoComplete={creating ? "new-password" : "current-password"}
          aria-describedby={creating ? "password-hint" : undefined}
        />
        {creating && (
          <span id="password-hint" className="text-sm font-normal text-soft">
            At least 8 characters
          </span>
        )}
      </label>
      <ErrorNote>{error}</ErrorNote>
      <button className="btn btn-main min-h-11" disabled={busy}>
        {creating ? "Create account" : "Sign in"}
      </button>
      <p className="text-soft">
        {creating ? "Already have an account? " : "First time here? "}
        <Link className="linkish text-ink" href={creating ? "/sign-in" : "/sign-up"}>
          {creating ? "Sign in" : "Create an account"}
        </Link>
      </p>
    </form>
  );
}
