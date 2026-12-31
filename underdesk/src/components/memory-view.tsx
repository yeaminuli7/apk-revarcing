"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import type { Memory } from "@/db/schema";
import { ConfirmButton, ErrorNote, PageHead } from "@/components/ui";
import { api, messageOf } from "@/lib/client";

export function MemoryView({
  memories,
  messageCount,
  byMeaning,
}: {
  memories: Memory[];
  messageCount: number;
  byMeaning: boolean;
}) {
  const [editing, setEditing] = useState("");
  const [formKey, setFormKey] = useState(0);

  return (
    <div className="mx-auto grid max-w-3xl gap-8 px-5 py-8 sm:px-8 sm:py-10">
      <PageHead title="Memory">
        Facts your assistants can use in any chat. They also search your{" "}
        {messageCount === 1 ? "1 past message" : `${messageCount.toLocaleString("en")} past messages`} for
        anything related to what you ask.
      </PageHead>
      {!byMeaning && (
        <p className="rounded-md bg-lamp-pale px-4 py-3">
          Only matching words are found right now. Download <strong>Memory search</strong> from{" "}
          <Link href="/models" className="linkish">
            Models
          </Link>{" "}
          to also find messages that mean the same thing.
        </p>
      )}

      <section className="grid gap-3 rounded-lg bg-desk p-4 sm:p-5">
        <h2 className="font-semibold">Add a memory</h2>
        <MemoryForm key={formKey} onDone={() => setFormKey((k) => k + 1)} />
        <p className="text-[0.9375rem] text-soft">
          In a chat, start a message with &ldquo;remember that&rdquo; to add one without leaving.
        </p>
      </section>

      {memories.length === 0 ? (
        <p className="text-soft">
          Nothing saved yet. Useful ones are your job, the languages you use, or how you like answers written.
        </p>
      ) : (
        <ul className="grid gap-px overflow-hidden rounded-md border border-line bg-line">
          {memories.map((m) => (
            <li key={m.id} className="bg-white px-4 py-3.5 sm:px-5">
              {editing === m.id ? (
                <MemoryForm memory={m} onDone={() => setEditing("")} onCancel={() => setEditing("")} />
              ) : (
                <MemoryRow memory={m} onEdit={() => setEditing(m.id)} />
              )}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

function MemoryRow({ memory, onEdit }: { memory: Memory; onEdit: () => void }) {
  const router = useRouter();
  return (
    <div className="flex flex-wrap items-start justify-between gap-x-6 gap-y-1">
      <div className="min-w-0 flex-[1_1_18rem]">
        <p className="break-words whitespace-pre-wrap">{memory.content}</p>
        <p className="text-[0.875rem] text-soft">{memory.pinned ? "Used in every chat" : "Used when it’s relevant"}</p>
      </div>
      <div className="flex gap-5">
        <button type="button" className="act" onClick={onEdit}>
          Edit
        </button>
        <ConfirmButton
          label="Delete"
          title="Delete this memory?"
          body="Assistants will stop using it. If you also said it in a chat, that message can still be recalled."
          action="Delete memory"
          onConfirm={async () => {
            await api("DELETE", `/api/memories/${memory.id}`);
            router.refresh();
          }}
        />
      </div>
    </div>
  );
}

function MemoryForm({
  memory,
  onDone,
  onCancel,
}: {
  memory?: Memory;
  onDone: () => void;
  onCancel?: () => void;
}) {
  const router = useRouter();
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  return (
    <form
      className="grid gap-3"
      onSubmit={async (event) => {
        event.preventDefault();
        const data = new FormData(event.currentTarget);
        setBusy(true);
        setError("");
        try {
          await api(memory ? "PATCH" : "POST", `/api/memories${memory ? `/${memory.id}` : ""}`, {
            content: data.get("content"),
            pinned: data.has("pinned"),
          });
          router.refresh();
          onDone();
        } catch (e) {
          setError(messageOf(e));
        }
        setBusy(false);
      }}
    >
      <textarea
        name="content"
        rows={2}
        aria-label="What to remember"
        className="field"
        defaultValue={memory?.content}
        autoFocus={Boolean(memory)}
        placeholder="I teach chemistry to 14 year olds"
      />
      <ErrorNote>{error}</ErrorNote>
      <div className="flex flex-wrap items-center justify-between gap-3">
        <label className="flex gap-2.5">
          <input type="checkbox" name="pinned" className="check" defaultChecked={memory?.pinned} />
          Use in every chat
        </label>
        <span className="flex gap-2">
          {onCancel && (
            <button type="button" className="btn btn-line" onClick={onCancel}>
              Cancel
            </button>
          )}
          <button className="btn btn-main" disabled={busy}>
            {memory ? "Save changes" : "Add memory"}
          </button>
        </span>
      </div>
    </form>
  );
}
