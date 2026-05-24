import * as vscode from 'vscode';
import * as path from 'path';
import {
  LanguageClient,
  LanguageClientOptions,
  ServerOptions
} from 'vscode-languageclient/node';

let client: LanguageClient | undefined;

export function activate(context: vscode.ExtensionContext): void {
  const startCommand = vscode.commands.registerCommand('amyLsp.start', () => startClient(context));
  context.subscriptions.push(startCommand);

  if (vscode.window.activeTextEditor?.document.languageId === 'amy') {
    void startClient(context);
  }

  vscode.workspace.onDidOpenTextDocument(document => {
    if (document.languageId === 'amy') {
      void startClient(context);
    }
  }, null, context.subscriptions);
}

async function startClient(context: vscode.ExtensionContext): Promise<void> {
  if (client) {
    return;
  }

  const workspaceFolder = await resolveProjectRoot();
  if (!workspaceFolder) {
    vscode.window.showErrorMessage('Amy LSP: open a workspace folder before starting the server.');
    return;
  }

  const config = vscode.workspace.getConfiguration('amyLsp');
  const command = config.get<string>('serverCommand', 'sbt');
  const args = config.get<string[]>('serverArgs', ['--error', 'run', '--lsp']);

  const serverOptions: ServerOptions = {
    command,
    args,
    options: {
      cwd: workspaceFolder
    }
  };

  const clientOptions: LanguageClientOptions = {
    documentSelector: [
      { scheme: 'file', language: 'amy' }
    ],
    synchronize: {
      fileEvents: vscode.workspace.createFileSystemWatcher('**/*.amy')
    }
  };

  client = new LanguageClient(
    'amy-language-server',
    'Amy Language Server',
    serverOptions,
    clientOptions
  );

  context.subscriptions.push({
    dispose: () => {
      if (client) {
        void client.stop();
        client = undefined;
      }
    }
  });

  void client.start();
}

async function resolveProjectRoot(): Promise<string | undefined> {
  const buildFiles = await vscode.workspace.findFiles('**/build.sbt', '**/node_modules/**', 1);
  if (buildFiles.length > 0) {
    return path.dirname(buildFiles[0].fsPath);
  }

  return vscode.workspace.workspaceFolders?.[0]?.uri.fsPath;
}

export async function deactivate(): Promise<void> {
  if (!client) {
    return;
  }

  const stopped = client.stop();
  client = undefined;
  await stopped;
}