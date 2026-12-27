<#ftl output_format="HTML">
<#import "layout.ftlh" as layout>
<#assign requester = verifiedHost?has_content?then(verifiedHost, appName)>
<@layout.page title="Connect an app">
    <h1>Allow <strong>${requester}</strong> to read your news?</h1>
    <p>It will be able to read:</p>
    <ul>
        <li>your briefs and their sources</li>
        <li>your news items, with their scores and whether you read or saved them</li>
    </ul>
    <p>It cannot change anything. It keeps this access until you disconnect it in the settings of Morning Deck.</p>
    <#if local>
        <p class="warning">Access goes to an app on this device (<strong>${destination}</strong>). Only continue if you just started connecting this app yourself.</p>
    <#else>
        <p class="warning">Access goes to <strong>${destination}</strong>.<#if !verifiedHost?has_content> The name above was chosen by the app and is not verified.</#if> Only continue if you trust this site.</p>
    </#if>
    <p class="muted">Signed in as ${username}</p>
    <div class="actions">
        <form method="post" action="/oauth2/authorize">
            <input type="hidden" name="client_id" value="${clientId}">
            <input type="hidden" name="state" value="${state}">
            <button type="submit" class="secondary">Deny</button>
        </form>
        <form method="post" action="/oauth2/authorize">
            <input type="hidden" name="client_id" value="${clientId}">
            <input type="hidden" name="state" value="${state}">
            <input type="hidden" name="scope" value="${scope}">
            <button type="submit">Allow</button>
        </form>
    </div>
</@layout.page>
