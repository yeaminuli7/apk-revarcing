import Link from "next/link";

export default function NotFound() {
  return (
    <main className="mx-auto grid min-h-dvh max-w-md content-center gap-4 px-6">
      <h1 className="text-3xl font-bold">There&rsquo;s nothing here</h1>
      <p className="text-soft">
        It may have been deleted, or it belongs to another account.
      </p>
      <p>
        <Link href="/chat" className="btn btn-main">
          Start a chat
        </Link>
      </p>
    </main>
  );
}
