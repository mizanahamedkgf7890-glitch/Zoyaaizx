import { useEffect, useState } from "react";
import { Check, Copy, FileCode2, Terminal } from "lucide-react";

interface ProjectFile {
  path: string;
  content: string;
}

interface AndroidProjectViewerProps {
  mode: "source" | "apk";
}

export function AndroidProjectViewer({ mode }: AndroidProjectViewerProps) {
  const [files, setFiles] = useState<ProjectFile[]>([]);
  const [selectedPath, setSelectedPath] = useState<string>("");
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    let active = true;
    fetch("/api/project/files")
      .then((res) => {
        if (!res.ok) throw new Error("Could not load Android project files.");
        return res.json();
      })
      .then((data: { files: ProjectFile[] }) => {
        if (!active) return;
        setFiles(data.files);
        const preferred =
          mode === "apk"
            ? ".github/workflows/android-release.yml"
            : "app/src/main/kotlin/com/zoya/ai/ui/ZoyaScreen.kt";
        const found = data.files.find((f) => f.path === preferred) ?? data.files[0];
        setSelectedPath(found?.path ?? "");
        setLoading(false);
      })
      .catch((err) => {
        if (!active) return;
        setError(err instanceof Error ? err.message : "Failed to load files.");
        setLoading(false);
      });

    return () => {
      active = false;
    };
  }, [mode]);

  const activeFile = files.find((f) => f.path === selectedPath) ?? null;

  const handleCopy = async () => {
    if (!activeFile) return;
    await navigator.clipboard.writeText(activeFile.content);
    setCopied(true);
    setTimeout(() => setCopied(false), 1800);
  };

  if (mode === "apk") {
    const workflowFile = files.find((f) => f.path === ".github/workflows/android-release.yml");
    return (
      <div className="mx-auto w-full max-w-6xl space-y-10 px-6 py-8">
        <div className="grid gap-8 lg:grid-cols-12">
          <section className="space-y-6 lg:col-span-5">
            <div>
              <h1 className="font-display text-2xl font-semibold tracking-tight text-slate-50">
                Build &amp; Install the ZOYA AI APK
              </h1>
              <p className="mt-2 text-sm leading-relaxed text-slate-400">
                Compile locally in Android Studio or publish signed debug APKs automatically through
                GitHub Actions with artifact protection.
              </p>
            </div>

            <div className="space-y-5 border-t border-slate-800/80 pt-5">
              <div>
                <h2 className="font-display text-sm font-semibold text-slate-100">
                  01. Configure Gemini Key in App Settings
                </h2>
                <p className="mt-1.5 text-sm text-slate-400">
                  No API key is baked into <code className="text-slate-200">BuildConfig</code> or
                  APK builds. Open the{" "}
                  <code className="text-violet-300">API Key Management</code> screen inside the
                  installed Android app to store your Gemini key (encrypted via Android Keystore
                  AES-256-GCM) or connect an HTTPS backend proxy.
                </p>
              </div>

              <div>
                <h2 className="font-display text-sm font-semibold text-slate-100">
                  02. Run Unit Tests &amp; Build Debug APK
                </h2>
                <pre className="mt-2 overflow-x-auto rounded-xl border border-slate-800 bg-[#0D101A] p-3.5 font-mono text-xs leading-relaxed text-slate-200">
{`gradle testDebugUnitTest
gradle assembleDebug`}
                </pre>
              </div>

              <div>
                <h2 className="font-display text-sm font-semibold text-slate-100">
                  03. Install on Your Android Phone
                </h2>
                <pre className="mt-2 overflow-x-auto rounded-xl border border-slate-800 bg-[#0D101A] p-3.5 font-mono text-xs leading-relaxed text-slate-200">
{`adb install -r app/build/outputs/apk/debug/ZOYA-AI-v1.0.0-debug.apk`}
                </pre>
                <p className="mt-2 text-xs text-slate-400">
                  Or copy the APK to your device storage and open it to install directly.
                </p>
              </div>

              <div className="border-t border-slate-800/80 pt-4">
                <h2 className="font-display text-sm font-semibold text-slate-100">
                  04. Release Failure Protection
                </h2>
                <p className="mt-1.5 text-sm text-slate-400">
                  The workflow uploads <code className="text-slate-200">zoya-ai-debug-apk</code>{" "}
                  before calling <code className="text-slate-200">gh release create --latest</code>{" "}
                  with <code className="text-slate-200">continue-on-error: true</code>, followed by{" "}
                  <code className="text-slate-200">Report APK download result</code>.
                </p>
              </div>
            </div>
          </section>

          <section className="lg:col-span-7">
            <div className="overflow-hidden rounded-2xl border border-slate-800 bg-[#0B0E17]">
              <div className="flex items-center justify-between border-b border-slate-800 px-4 py-3">
                <div className="flex items-center gap-2 text-xs font-medium text-slate-300">
                  <Terminal className="h-4 w-4 text-violet-400" />
                  <span className="font-mono">.github/workflows/android-release.yml</span>
                </div>
                {workflowFile && (
                  <button
                    onClick={async () => {
                      await navigator.clipboard.writeText(workflowFile.content);
                      setCopied(true);
                      setTimeout(() => setCopied(false), 1800);
                    }}
                    className="flex min-h-[36px] items-center gap-1.5 rounded-lg border border-slate-700/80 px-3 py-1.5 text-xs font-medium text-slate-200 transition-colors hover:bg-slate-800"
                  >
                    {copied ? <Check className="h-3.5 w-3.5 text-sky-400" /> : <Copy className="h-3.5 w-3.5" />}
                    <span>{copied ? "Copied" : "Copy Workflow"}</span>
                  </button>
                )}
              </div>
              <pre className="max-h-[560px] overflow-auto p-4 font-mono text-xs leading-relaxed text-slate-300">
                {loading ? "Loading workflow..." : error ? error : workflowFile?.content}
              </pre>
            </div>
          </section>
        </div>
      </div>
    );
  }

  return (
    <div className="mx-auto w-full max-w-6xl px-6 py-8">
      <div className="mb-6 flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="font-display text-2xl font-semibold tracking-tight text-slate-50">
            Native Android Kotlin &amp; Jetpack Compose Source
          </h1>
          <p className="mt-1 text-sm text-slate-400">
            Kotlin 2.0 · Jetpack Compose · SpeechRecognizer · Female Text-to-Speech · 4GB RAM Tuned
          </p>
        </div>
      </div>

      {loading ? (
        <div className="rounded-2xl border border-slate-800 bg-[#0B0E17] p-8 text-sm text-slate-400">
          Loading Android project files...
        </div>
      ) : error ? (
        <div className="rounded-2xl border border-rose-500/30 bg-rose-950/20 p-6 text-sm text-rose-200">
          {error}
        </div>
      ) : (
        <div className="grid gap-6 lg:grid-cols-12">
          <aside className="rounded-2xl border border-slate-800 bg-[#0B0E17] p-3 lg:col-span-4">
            <div className="space-y-1">
              {files.map((file) => {
                const isSelected = file.path === selectedPath;
                return (
                  <button
                    key={file.path}
                    onClick={() => setSelectedPath(file.path)}
                    className={`flex min-h-[40px] w-full items-center gap-2.5 rounded-xl px-3 py-2 text-left text-xs transition-colors ${
                      isSelected
                        ? "bg-violet-600/20 font-medium text-slate-50"
                        : "text-slate-400 hover:bg-slate-800/60 hover:text-slate-200"
                    }`}
                  >
                    <FileCode2
                      className={`h-4 w-4 shrink-0 ${
                        isSelected ? "text-violet-400" : "text-slate-500"
                      }`}
                    />
                    <span className="truncate font-mono">{file.path}</span>
                  </button>
                );
              })}
            </div>
          </aside>

          <section className="overflow-hidden rounded-2xl border border-slate-800 bg-[#0B0E17] lg:col-span-8">
            <div className="flex items-center justify-between border-b border-slate-800 px-4 py-3">
              <span className="truncate font-mono text-xs text-slate-300">
                {activeFile?.path}
              </span>
              <button
                onClick={handleCopy}
                className="flex min-h-[36px] shrink-0 items-center gap-1.5 rounded-lg border border-slate-700/80 px-3 py-1.5 text-xs font-medium text-slate-200 transition-colors hover:bg-slate-800"
              >
                {copied ? <Check className="h-3.5 w-3.5 text-sky-400" /> : <Copy className="h-3.5 w-3.5" />}
                <span>{copied ? "Copied" : "Copy File"}</span>
              </button>
            </div>
            <pre className="max-h-[580px] overflow-auto p-4 font-mono text-xs leading-relaxed text-slate-200">
              {activeFile?.content}
            </pre>
          </section>
        </div>
      )}
    </div>
  );
}
