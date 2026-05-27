const vscode = require('vscode');
const { LanguageClient } = require('vscode-languageclient/node');

let client;

function activate(context) {
  const serverOptions = {
    command: '/Users/adi/Desktop/Lab_lexer_CLP/amyc',
    args: []
  };

  const clientOptions = {
    documentSelector: [{ scheme: 'file', language: 'amy' }]
  };

  client = new LanguageClient('amy', 'Amy LSP', serverOptions, clientOptions);
  context.subscriptions.push(client.start());
}

function deactivate() {
  if (!client) {
    return undefined;
  }
  return client.stop();
}

module.exports = { activate, deactivate };
