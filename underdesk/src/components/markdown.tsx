"use client";

import { memo, useRef, useState, type ComponentProps } from "react";
import ReactMarkdown from "react-markdown";
import remarkGfm from "remark-gfm";

function CodeBlock(props: ComponentProps<"pre">) {
  const ref = useRef<HTMLPreElement>(null);
  const [copied, setCopied] = useState(false);
  return (
    <div className="relative">
      <pre
        ref={ref}
        className="overflow-x-auto rounded-md bg-ink p-4 pt-10 font-mono text-[0.875rem] leading-relaxed text-[#e6edf0]"
      >
        {props.children}
      </pre>
      <button
        type="button"
        className="absolute top-2 right-3 min-h-8 text-sm font-medium text-[#c3ced3] hover:text-white"
        onClick={async () => {
          try {
            await navigator.clipboard.writeText(ref.current?.innerText ?? "");
            setCopied(true);
            setTimeout(() => setCopied(false), 1600);
          } catch {
            // Selecting the text still works.
          }
        }}
      >
        {copied ? "Copied" : "Copy code"}
      </button>
    </div>
  );
}

const plugins = [remarkGfm];
const components = {
  pre: CodeBlock,
  a: (props: ComponentProps<"a">) => (
    <a href={props.href} target="_blank" rel="noreferrer noopener">
      {props.children}
    </a>
  ),
  // A model must not be able to make the page fetch something from the web.
  img: (props: ComponentProps<"img">) => <span>{props.alt || "[image]"}</span>,
};

export const Markdown = memo(function Markdown({ text }: { text: string }) {
  return (
    <div className="prose-reply min-w-0 break-words">
      <ReactMarkdown remarkPlugins={plugins} components={components}>
        {text}
      </ReactMarkdown>
    </div>
  );
});
