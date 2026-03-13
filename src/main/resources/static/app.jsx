const { useState } = React;

// ── Create Section ────────────────────────────────────────────────────────────

function CreateSection() {
    const [form, setForm] = useState({ longUrl: "", customCode: "", expirationDate: "" });
    const [result, setResult] = useState(null);
    const [error, setError] = useState("");
    const [isSubmitting, setIsSubmitting] = useState(false);

    function handleChange(e) {
        const { name, value } = e.target;
        setForm(curr => ({ ...curr, [name]: value }));
    }

    async function handleSubmit(e) {
        e.preventDefault();
        setIsSubmitting(true);
        setResult(null);
        setError("");

        const payload = {
            longUrl: form.longUrl,
            customCode: form.customCode.trim() || null,
            expirationDate: form.expirationDate ? form.expirationDate + ":00" : null,
        };

        try {
            const res = await fetch("/v1/url", {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify(payload),
            });
            const data = await res.json();
            if (!res.ok) throw new Error(data.message || "Unable to create a short URL right now.");
            setResult(data);
            setForm({ longUrl: "", customCode: "", expirationDate: "" });
        } catch (err) {
            setError(err.message);
        } finally {
            setIsSubmitting(false);
        }
    }

    return (
        <section className="panel">
            <h2 className="panel-title">Shorten a URL</h2>

            <form className="form" onSubmit={handleSubmit}>
                <label className="field">
                    <span>Long URL</span>
                    <input className="input" name="longUrl" type="url"
                        placeholder="https://example.com/articles/system-design"
                        value={form.longUrl} onChange={handleChange} required />
                </label>

                <div className="grid">
                    <label className="field">
                        <span>Custom code</span>
                        <input className="input" name="customCode" type="text"
                            maxLength="20" placeholder="team-demo"
                            value={form.customCode} onChange={handleChange} />
                    </label>
                    <label className="field">
                        <span>Expiration date</span>
                        <input className="input" name="expirationDate" type="datetime-local"
                            value={form.expirationDate} onChange={handleChange} />
                    </label>
                </div>

                <button className="button" type="submit" disabled={isSubmitting}>
                    {isSubmitting ? "Creating…" : "Create short URL"}
                </button>
            </form>

            {result && (
                <div className="message success">
                    <h3 className="message-title">Short URL created</h3>
                    <p><strong>Short URL:</strong>{" "}
                        <a href={result.shortUrl} target="_blank" rel="noreferrer">{result.shortUrl}</a>
                    </p>
                    <p><strong>Short code:</strong> {result.shortCode}</p>
                    <p><strong>Original URL:</strong> {result.longUrl}</p>
                    <p><strong>Custom code:</strong> {result.customCode ? "Yes" : "No"}</p>
                    <p><strong>Expiration:</strong> {result.expirationDate || "None"}</p>
                </div>
            )}

            {error && (
                <div className="message error">
                    <h3 className="message-title">Request failed</h3>
                    <p>{error}</p>
                </div>
            )}
        </section>
    );
}

// ── Stats Section ─────────────────────────────────────────────────────────────

function StatsSection() {
    const [shortCode, setShortCode] = useState("");
    const [stats, setStats] = useState(null);
    const [error, setError] = useState("");
    const [isLoading, setIsLoading] = useState(false);
    const [confirmDelete, setConfirmDelete] = useState(false);
    const [isDeleting, setIsDeleting] = useState(false);

    async function handleLookup(e) {
        e.preventDefault();
        setIsLoading(true);
        setStats(null);
        setError("");
        setConfirmDelete(false);

        try {
            const res = await fetch(`/v1/url/${shortCode.trim()}/stats`);
            const data = await res.json();
            if (!res.ok) throw new Error(data.message || "Short code not found.");
            setStats(data);
        } catch (err) {
            setError(err.message);
        } finally {
            setIsLoading(false);
        }
    }

    async function handleDelete() {
        setIsDeleting(true);
        try {
            const res = await fetch(`/v1/url/${stats.shortCode}`, { method: "DELETE" });
            if (!res.ok) {
                const data = await res.json();
                throw new Error(data.message || "Delete failed.");
            }
            setStats(null);
            setShortCode("");
            setConfirmDelete(false);
            setError("");
        } catch (err) {
            setError(err.message);
        } finally {
            setIsDeleting(false);
        }
    }

    function fmt(dt) {
        if (!dt) return "—";
        return new Date(dt).toLocaleString();
    }

    return (
        <section className="panel">
            <h2 className="panel-title">Lookup / Stats</h2>

            <form className="form" onSubmit={handleLookup}>
                <label className="field">
                    <span>Short code</span>
                    <input className="input" type="text" placeholder="abcd12"
                        value={shortCode} onChange={e => setShortCode(e.target.value)}
                        maxLength="20" required />
                </label>
                <button className="button" type="submit" disabled={isLoading}>
                    {isLoading ? "Looking up…" : "Look up"}
                </button>
            </form>

            {stats && (
                <div className="message success">
                    <h3 className="message-title">
                        Stats for <code>{stats.shortCode}</code>
                        {stats.expired && <span className="badge-expired"> Expired</span>}
                    </h3>
                    <p><strong>Short URL:</strong>{" "}
                        <a href={stats.shortUrl} target="_blank" rel="noreferrer">{stats.shortUrl}</a>
                    </p>
                    <p><strong>Original URL:</strong> {stats.longUrl}</p>
                    <p><strong>Clicks:</strong> {stats.clickCount}</p>
                    <p><strong>Custom code:</strong> {stats.customCode ? "Yes" : "No"}</p>
                    <p><strong>Created:</strong> {fmt(stats.createdAt)}</p>
                    <p><strong>Expires:</strong> {stats.expiresAt ? fmt(stats.expiresAt) : "Never"}</p>
                    <p><strong>Last accessed:</strong> {fmt(stats.lastAccessedAt)}</p>

                    <div className="delete-zone">
                        {!confirmDelete ? (
                            <button className="button button-danger"
                                onClick={() => setConfirmDelete(true)}>
                                Delete this URL
                            </button>
                        ) : (
                            <div className="confirm-row">
                                <span>Are you sure?</span>
                                <button className="button button-danger"
                                    onClick={handleDelete} disabled={isDeleting}>
                                    {isDeleting ? "Deleting…" : "Yes, delete"}
                                </button>
                                <button className="button button-ghost"
                                    onClick={() => setConfirmDelete(false)}>
                                    Cancel
                                </button>
                            </div>
                        )}
                    </div>
                </div>
            )}

            {error && (
                <div className="message error">
                    <h3 className="message-title">Error</h3>
                    <p>{error}</p>
                </div>
            )}
        </section>
    );
}

// ── Root ──────────────────────────────────────────────────────────────────────

function App() {
    return (
        <main className="page">
            <div className="card">
                <header className="header">
                    <p className="eyebrow">Experiment 1</p>
                    <h1 className="title">Counter-based URL shortener</h1>
                    <p className="intro">
                        Redis counter → Base62 → unique short code. Redirects served from
                        Redis cache. Click counts flushed to DB every 5 minutes.
                    </p>
                </header>
                <div className="card-body">
                    <CreateSection />
                    <hr className="divider" />
                    <StatsSection />
                </div>
            </div>
            <p className="api-note">
                <code>POST /v1/url</code> · <code>GET /{"{shortCode}"}</code> ·{" "}
                <code>GET /v1/url/{"{shortCode}"}/stats</code> ·{" "}
                <code>DELETE /v1/url/{"{shortCode}"}</code>
            </p>
        </main>
    );
}

ReactDOM.createRoot(document.getElementById("root")).render(<App />);
