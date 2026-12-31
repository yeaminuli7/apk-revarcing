# Underdesk

Download AI models and run them on your own computer. Chats are stored, past
messages are recalled when they're relevant, and everything works from the
browser or the terminal. No graphics card needed.

## Run it

You need Node.js 20 or newer and PostgreSQL. If you don't have PostgreSQL,
Docker can run it:

    docker run -d --name underdesk-db -p 5432:5432 \
      -e POSTGRES_PASSWORD=postgres -e POSTGRES_DB=app_db \
      -v underdesk:/var/lib/postgresql/data postgres:17

Then, in this folder:

    npm install
    cp .env.example .env
    npx drizzle-kit push      # creates the tables
    npm run build
    npm start

Open http://localhost:3000, create an account and download the suggested model.
If your database address is different, change it in both `.env` and
`drizzle.config.json`.

## From the terminal

    node public/underdesk.mjs login
    node public/underdesk.mjs chat

`node public/underdesk.mjs help` lists every command.

## How it stays fast on a processor

- `node-llama-cpp` runs 4-bit models with the processor's vector instructions.
- The engine keeps what it has already read. A follow-up only costs its own
  words. Long chats are shortened in large steps so that this keeps working.
- One model and one reply at a time. Others wait their turn.
- Settings has a speed test that finds the best number of threads.
- The model leaves memory after ten unused minutes.

## How it remembers

Statements from your messages, longer replies and saved memories are cut into
passages. A 117 MB embedding model compares them by meaning with each new
message, and up to four related ones are sent along. Without that model, the
passages are searched by word. See `src/lib/recall.ts`.

## Where things are

| Path | What it does |
| --- | --- |
| `src/lib/engine.ts` | Loads models and writes replies |
| `src/lib/recall.ts` | Saves and finds past messages |
| `src/lib/library.ts` | Downloads, resumes and checks model files |
| `src/lib/replies.ts` | Runs a reply and streams it to whoever is watching |
| `src/lib/catalog.ts` | The list of suggested models |
| `src/db/schema.ts` | Tables |
| `public/underdesk.mjs` | The command line tool |
