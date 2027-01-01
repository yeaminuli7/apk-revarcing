"use client";

export default function AppError({ reset }: { reset: () => void }) {
  return (
    <div className="mx-auto grid max-w-md gap-4 px-6 py-24">
      <h1 className="text-2xl font-bold">This page couldn&rsquo;t load</h1>
      <p className="text-soft">
        The database may be starting up or stopped. Your chats and models are not affected.
      </p>
      <p>
        <button type="button" className="btn btn-main" onClick={reset}>
          Try again
        </button>
      </p>
    </div>
  );
}
