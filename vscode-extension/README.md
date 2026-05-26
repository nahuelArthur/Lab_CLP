# Amy Language Client

This extension launches the Amy language server from the workspace root and enables hover, go to definition, and references for `.amy` files.

## Development

1. Open `Lab_2/vscode-extension` in VS Code.
2. Run `npm install`.
3. Press `F5` to start an Extension Development Host.
4. Open an `.amy` file from the repository and use hover, `F12`, or `Shift+F12`.

## Server command

By default, the extension runs:

```text
sbt --error run --lsp
```

If your local `sbt` setup needs different arguments, adjust `amyLsp.serverCommand` or `amyLsp.serverArgs` in VS Code settings.