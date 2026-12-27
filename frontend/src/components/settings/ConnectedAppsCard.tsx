import { useEffect, useState } from 'react';
import { formatDistanceToNow } from 'date-fns';
import { Copy, Plug } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { ConfirmDialog } from '@/components/shared/ConfirmDialog';
import { toast } from '@/hooks/use-toast';
import { apiClient, ConnectedApp, ConnectedApps } from '@/lib/api';

/** Shows how to connect an AI agent through MCP, and the agents that are connected. */
export function ConnectedAppsCard() {
  const [connected, setConnected] = useState<ConnectedApps | null>(null);
  const [failed, setFailed] = useState(false);
  const [appToDisconnect, setAppToDisconnect] = useState<ConnectedApp | null>(null);
  const [isDisconnecting, setIsDisconnecting] = useState(false);

  useEffect(() => {
    apiClient.getConnectedApps().then(setConnected).catch((error) => {
      console.error('Failed to fetch connected apps:', error);
      setFailed(true);
    });
  }, []);

  const copyUrl = async (url: string) => {
    try {
      await navigator.clipboard.writeText(url);
      toast({ title: 'Address copied' });
    } catch {
      toast({ title: 'Copy failed', description: 'Select the address and copy it yourself.', variant: 'destructive' });
    }
  };

  const disconnect = async (app: ConnectedApp) => {
    setIsDisconnecting(true);
    try {
      await apiClient.disconnectApp(app.id);
      setConnected((current) => current && { ...current, apps: current.apps.filter(({ id }) => id !== app.id) });
      toast({ title: 'App disconnected', description: `${app.name} can no longer read your news.` });
    } catch (error) {
      toast({
        title: 'Disconnect failed',
        description: error instanceof Error ? error.message : 'Failed to disconnect the app',
        variant: 'destructive',
      });
    } finally {
      setIsDisconnecting(false);
      setAppToDisconnect(null);
    }
  };

  return (
    <Card>
      <CardHeader>
        <CardTitle>Connected apps</CardTitle>
        <CardDescription>
          Let an AI agent, such as Claude, search and read your news. Agents cannot change anything.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-4">
        {failed && <p className="text-sm text-destructive">Connected apps could not be loaded. Reload the page to try again.</p>}
        {connected && (
          <>
            <div className="space-y-2">
              <Label htmlFor="mcpUrl">MCP server address</Label>
              <div className="flex gap-2">
                <Input id="mcpUrl" value={connected.mcpUrl} readOnly onFocus={(e) => e.target.select()} />
                <Button variant="outline" size="icon" aria-label="Copy address" onClick={() => copyUrl(connected.mcpUrl)}>
                  <Copy className="h-4 w-4" />
                </Button>
              </div>
              <p className="text-sm text-muted-foreground">
                Add this address to your agent as a remote MCP server or custom connector, then sign in when it asks.
              </p>
            </div>

            {connected.apps.length === 0 ? (
              <p className="text-sm text-muted-foreground">No app is connected.</p>
            ) : (
              <ul className="divide-y">
                {connected.apps.map((app) => (
                  <li key={app.id} className="flex items-center justify-between gap-3 py-3">
                    <div className="flex min-w-0 items-center gap-3">
                      <Plug className="h-5 w-5 shrink-0 text-muted-foreground" />
                      <div className="min-w-0">
                        <p className="truncate font-medium">{app.name}</p>
                        <p className="text-sm text-muted-foreground">
                          Connected {formatDistanceToNow(new Date(app.connectedAt), { addSuffix: true })}, last active{' '}
                          {formatDistanceToNow(new Date(app.lastUsedAt), { addSuffix: true })}
                        </p>
                      </div>
                    </div>
                    <Button variant="outline" aria-label={`Disconnect ${app.name}`} onClick={() => setAppToDisconnect(app)}>
                      Disconnect
                    </Button>
                  </li>
                ))}
              </ul>
            )}
          </>
        )}
        <ConfirmDialog
          open={!!appToDisconnect}
          onOpenChange={(open) => !open && setAppToDisconnect(null)}
          title="Disconnect app"
          description={`"${appToDisconnect?.name}" will no longer be able to read your news. You can connect it again later.`}
          confirmLabel="Disconnect"
          variant="destructive"
          onConfirm={() => appToDisconnect && disconnect(appToDisconnect)}
          isLoading={isDisconnecting}
        />
      </CardContent>
    </Card>
  );
}
