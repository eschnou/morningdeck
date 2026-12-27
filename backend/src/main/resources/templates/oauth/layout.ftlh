<#ftl output_format="HTML">
<#macro page title>
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <meta name="robots" content="noindex">
    <title>${title} - Morning Deck</title>
    <style>
        :root { color-scheme: light dark; --bg: #f7f7f5; --card: #fff; --text: #1c1c1a; --muted: #63635e; --border: #dcdcd6; --accent: #b4530a; --warn-bg: #fdf3e0; --warn-text: #7a4a00; --error: #b42318; }
        @media (prefers-color-scheme: dark) { :root { --bg: #161614; --card: #20201d; --text: #f0f0ec; --muted: #a8a8a0; --border: #3a3a35; --accent: #c2611a; --warn-bg: #3a2c10; --warn-text: #f5d79a; --error: #ff9a8f; } }
        * { box-sizing: border-box; }
        body { margin: 0; min-height: 100vh; display: grid; place-items: center; padding: 1.5rem; background: var(--bg); color: var(--text); font: 16px/1.5 system-ui, sans-serif; }
        main { width: 100%; max-width: 26rem; padding: 2rem; background: var(--card); border: 1px solid var(--border); border-radius: .75rem; }
        .brand { margin: 0 0 1.25rem; font-weight: 600; color: var(--muted); }
        h1 { margin: 0 0 1rem; font-size: 1.35rem; line-height: 1.3; }
        p, ul { margin: 0 0 1rem; }
        ul { padding-left: 1.25rem; }
        strong { overflow-wrap: anywhere; }
        label { display: block; margin-bottom: .25rem; font-weight: 500; }
        input { width: 100%; margin-bottom: 1rem; padding: .6rem .75rem; font: inherit; color: inherit; background: var(--bg); border: 1px solid var(--border); border-radius: .5rem; }
        button { flex: 1; width: 100%; padding: .65rem 1rem; font: inherit; font-weight: 600; cursor: pointer; border: 1px solid var(--accent); border-radius: .5rem; background: var(--accent); color: #fff; }
        button.secondary { background: transparent; border-color: var(--border); color: inherit; }
        :focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }
        .actions { display: flex; gap: .75rem; margin-top: 1.5rem; }
        .actions form { flex: 1; }
        .muted { color: var(--muted); font-size: .9rem; }
        .warning { padding: .75rem; border-radius: .5rem; background: var(--warn-bg); color: var(--warn-text); font-size: .95rem; }
        .error { color: var(--error); }
        a { color: inherit; }
    </style>
</head>
<body>
<main>
    <p class="brand">Morning Deck</p>
    <#nested>
</main>
</body>
</html>
</#macro>
