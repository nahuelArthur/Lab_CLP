"use strict";
var __createBinding = (this && this.__createBinding) || (Object.create ? (function(o, m, k, k2) {
    if (k2 === undefined) k2 = k;
    var desc = Object.getOwnPropertyDescriptor(m, k);
    if (!desc || ("get" in desc ? !m.__esModule : desc.writable || desc.configurable)) {
      desc = { enumerable: true, get: function() { return m[k]; } };
    }
    Object.defineProperty(o, k2, desc);
}) : (function(o, m, k, k2) {
    if (k2 === undefined) k2 = k;
    o[k2] = m[k];
}));
var __setModuleDefault = (this && this.__setModuleDefault) || (Object.create ? (function(o, v) {
    Object.defineProperty(o, "default", { enumerable: true, value: v });
}) : function(o, v) {
    o["default"] = v;
});
var __importStar = (this && this.__importStar) || (function () {
    var ownKeys = function(o) {
        ownKeys = Object.getOwnPropertyNames || function (o) {
            var ar = [];
            for (var k in o) if (Object.prototype.hasOwnProperty.call(o, k)) ar[ar.length] = k;
            return ar;
        };
        return ownKeys(o);
    };
    return function (mod) {
        if (mod && mod.__esModule) return mod;
        var result = {};
        if (mod != null) for (var k = ownKeys(mod), i = 0; i < k.length; i++) if (k[i] !== "default") __createBinding(result, mod, k[i]);
        __setModuleDefault(result, mod);
        return result;
    };
})();
Object.defineProperty(exports, "__esModule", { value: true });
exports.activate = activate;
exports.deactivate = deactivate;
const vscode = __importStar(require("vscode"));
const path = __importStar(require("path"));
const node_1 = require("vscode-languageclient/node");
let client;
function activate(context) {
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
async function startClient(context) {
    if (client) {
        return;
    }
    const workspaceFolder = await resolveProjectRoot();
    if (!workspaceFolder) {
        vscode.window.showErrorMessage('Amy LSP: open a workspace folder before starting the server.');
        return;
    }
    const config = vscode.workspace.getConfiguration('amyLsp');
    const command = config.get('serverCommand', 'sbt');
    const args = config.get('serverArgs', ['--error', 'run', '--lsp']);
    const serverOptions = {
        command,
        args,
        options: {
            cwd: workspaceFolder
        }
    };
    const clientOptions = {
        documentSelector: [
            { scheme: 'file', language: 'amy' }
        ],
        synchronize: {
            fileEvents: vscode.workspace.createFileSystemWatcher('**/*.amy')
        }
    };
    client = new node_1.LanguageClient('amy-language-server', 'Amy Language Server', serverOptions, clientOptions);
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
async function resolveProjectRoot() {
    const buildFiles = await vscode.workspace.findFiles('**/build.sbt', '**/node_modules/**', 1);
    if (buildFiles.length > 0) {
        return path.dirname(buildFiles[0].fsPath);
    }
    return vscode.workspace.workspaceFolders?.[0]?.uri.fsPath;
}
async function deactivate() {
    if (!client) {
        return;
    }
    const stopped = client.stop();
    client = undefined;
    await stopped;
}
//# sourceMappingURL=extension.js.map