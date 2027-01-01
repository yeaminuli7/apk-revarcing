import { Component, type ErrorInfo, type ReactNode } from "react";

type Props = {
  children: ReactNode;
  /** Shown after the message, to say what the person can do about it. */
  hint?: string;
  /** Changing this resets the boundary — pass the current tab, for example. */
  resetKey?: string | number;
};

type State = { error: Error | null };

/**
 * Catches a render error so the app never goes completely black.
 *
 * A single bad value inside a list (the role sheet used to read `.id` off an
 * undefined entry) unmounts the whole React tree and leaves a black screen with
 * nothing to act on. This puts a readable message and a way back on screen
 * instead.
 */
export class ErrorBoundary extends Component<Props, State> {
  state: State = { error: null };

  static getDerivedStateFromError(error: Error): State {
    return { error };
  }

  componentDidCatch(error: Error, info: ErrorInfo) {
    console.error("Underdesk render error:", error, info.componentStack);
  }

  componentDidUpdate(prev: Props) {
    if (this.state.error && prev.resetKey !== this.props.resetKey) {
      this.setState({ error: null });
    }
  }

  render() {
    const { error } = this.state;
    if (!error) return this.props.children;
    return (
      <div className="grid h-full place-items-center overflow-y-auto px-5 py-8">
        <div className="panel grid max-w-md gap-3 p-5">
          <h2 className="text-lg font-bold">Something went wrong on this screen</h2>
          <p className="text-[0.875rem] text-soft">
            {this.props.hint ?? "Nothing was lost. Try opening this screen again, or pick another tab below."}
          </p>
          <pre className="max-h-40 overflow-auto rounded-lg bg-sheet px-3 py-2 font-mono text-[0.75rem] whitespace-pre-wrap text-danger">
            {error.message}
          </pre>
          <button type="button" className="btn btn-main w-fit" onClick={() => this.setState({ error: null })}>
            Try again
          </button>
        </div>
      </div>
    );
  }
}
