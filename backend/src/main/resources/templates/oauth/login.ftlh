<#ftl output_format="HTML">
<#import "layout.ftlh" as layout>
<@layout.page title="Sign in">
    <h1>Sign in to connect an app</h1>
    <#if failed>
        <p class="error" role="alert">Sign-in failed. Check your username and password, and that you confirmed your email address.</p>
    </#if>
    <form method="post" action="/oauth2/login">
        <input type="hidden" name="${csrfParameter}" value="${csrfToken}">
        <label for="username">Username</label>
        <input id="username" name="username" autocomplete="username" autocapitalize="none" required autofocus>
        <label for="password">Password</label>
        <input id="password" name="password" type="password" autocomplete="current-password" required>
        <button type="submit">Sign in</button>
    </form>
    <p class="muted" style="margin: 1.25rem 0 0">No account yet? <a href="${appUrl}">Go to Morning Deck</a></p>
</@layout.page>
