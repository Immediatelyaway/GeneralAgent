import Cocoa
import WebKit

@MainActor
final class Client: NSObject, NSApplicationDelegate, WKNavigationDelegate, WKUIDelegate, WKDownloadDelegate {
    private let home = URL(string:"http://127.0.0.1:8180/index.html#/agent")!
    private var window: NSWindow!
    private let web = WKWebView()
    private let smoke = CommandLine.arguments.contains("--smoke-test")

    func applicationDidFinishLaunching(_ notification: Notification) {
        window = NSWindow(contentRect: NSRect(x:0,y:0,width:1150,height:760),
                          styleMask:[.titled,.closable,.miniaturizable,.resizable], backing:.buffered, defer:false)
        window.title = "GeneralAgent"
        window.minSize = NSSize(width:480,height:480)
        window.center()
        window.setFrameAutosaveName("GeneralAgent")
        web.navigationDelegate = self
        web.uiDelegate = self
        web.allowsBackForwardNavigationGestures = true
        window.contentView = web
        let bar = NSMenu()
        let app = NSMenu()
        bar.addItem(withTitle:"GeneralAgent",action:nil,keyEquivalent:"").submenu = app
        app.addItem(withTitle:"设置…",action:#selector(settings),keyEquivalent:",").target = self
        app.addItem(withTitle:"新聊天",action:#selector(newChat),keyEquivalent:"n").target = self
        app.addItem(withTitle:"重新载入",action:#selector(reloadPage),keyEquivalent:"r").target = self
        app.addItem(.separator())
        app.addItem(withTitle:"退出 GeneralAgent",action:#selector(NSApplication.terminate(_:)),keyEquivalent:"q")
        let edit = NSMenu(title:"编辑")
        bar.addItem(withTitle:"编辑",action:nil,keyEquivalent:"").submenu = edit
        for (name,action,key) in [("撤销","undo:","z"),("剪切","cut:","x"),("复制","copy:","c"),("粘贴","paste:","v"),("全选","selectAll:","a")] {
            edit.addItem(withTitle:name,action:Selector(action),keyEquivalent:key)
        }
        NSApp.mainMenu = bar
        if !smoke {
            window.makeKeyAndOrderFront(nil)
            NSApp.activate(ignoringOtherApps:true)
        }
        web.load(URLRequest(url:home))
    }

    @objc func settings() { web.evaluateJavaScript("location.hash='/settings/ai?view=provider'") }
    @objc func newChat() { web.evaluateJavaScript("document.querySelector('.agent-new-chat')?.click()") }
    @objc func reloadPage() { web.reload() }
    func applicationShouldTerminateAfterLastWindowClosed(_ sender:NSApplication) -> Bool { true }

    func webView(_ webView:WKWebView, didReceive challenge:URLAuthenticationChallenge,
                 completionHandler:@escaping (URLSession.AuthChallengeDisposition,URLCredential?)->Void) {
        let space = challenge.protectionSpace
        guard space.host == home.host, space.port == home.port, space.authenticationMethod == NSURLAuthenticationMethodHTTPBasic,
              challenge.previousFailureCount < 3 else { completionHandler(.cancelAuthenticationChallenge,nil); return }
        var password = smoke ? ProcessInfo.processInfo.environment["AGENT_DEMO_PASSWORD"] : nil
        if !smoke {
            let alert = NSAlert()
            alert.messageText = "登录本机 GeneralAgent"
            alert.informativeText = challenge.previousFailureCount == 0 ? "用户 1 · 输入本机 .env 中的 AGENT_DEMO_PASSWORD" : "密码不正确，请重试。"
            let field = NSSecureTextField(frame:NSRect(x:0,y:0,width:320,height:26))
            alert.accessoryView = field
            alert.window.initialFirstResponder = field
            alert.addButton(withTitle:"登录")
            alert.addButton(withTitle:"取消")
            if alert.runModal() == .alertFirstButtonReturn { password = field.stringValue }
        }
        guard let password else { completionHandler(.cancelAuthenticationChallenge,nil); return }
        completionHandler(.useCredential,URLCredential(user:"1",password:password,persistence:.forSession))
    }

    func webView(_ webView:WKWebView, decidePolicyFor action:WKNavigationAction,
                 decisionHandler:@escaping (WKNavigationActionPolicy)->Void) {
        guard let url=action.request.url else { decisionHandler(.cancel); return }
        let local = url.scheme == home.scheme && url.host == home.host && url.port == home.port
        if action.shouldPerformDownload && (local || url.scheme=="blob") { decisionHandler(.download); return }
        if local && action.targetFrame != nil { decisionHandler(.allow); return }
        decisionHandler(.cancel)
        if action.navigationType == .linkActivated && ["https","http"].contains(url.scheme ?? "") {
            NSWorkspace.shared.open(url)
        }
    }

    func webView(_ webView:WKWebView, runOpenPanelWith parameters:WKOpenPanelParameters,
                 initiatedByFrame frame:WKFrameInfo, completionHandler:@escaping ([URL]?)->Void) {
        let panel = NSOpenPanel()
        panel.allowsMultipleSelection = parameters.allowsMultipleSelection
        panel.beginSheetModal(for:window) { completionHandler($0 == .OK ? panel.urls : nil) }
    }
    func webView(_ webView:WKWebView, navigationAction:WKNavigationAction, didBecome download:WKDownload) {
        download.delegate = self
    }
    func download(_ download:WKDownload, decideDestinationUsing response:URLResponse, suggestedFilename:String,
                  completionHandler:@escaping (URL?)->Void) {
        let panel=NSSavePanel()
        panel.nameFieldStringValue = (suggestedFilename as NSString).lastPathComponent
        panel.beginSheetModal(for:window) { completionHandler($0 == .OK ? panel.url : nil) }
    }
    func webView(_ webView:WKWebView, didFailProvisionalNavigation navigation:WKNavigation!, withError error:Error) {
        if (error as NSError).code == NSURLErrorCancelled { return }
        if smoke { exit(1) }
        let alert=NSAlert()
        alert.messageText="无法连接本机服务"
        alert.informativeText="请先运行 desktop/start.command，检查 8180 端口与登录密码。"
        alert.addButton(withTitle:"重试")
        alert.addButton(withTitle:"退出")
        alert.beginSheetModal(for:window) { result in
            if result == .alertFirstButtonReturn { webView.load(URLRequest(url:self.home)) }
            else { NSApp.terminate(nil) }
        }
    }

    func webView(_ webView:WKWebView, didFinish navigation:WKNavigation!) {
        guard smoke else { return }
        DispatchQueue.main.asyncAfter(deadline:.now()+2) {
            webView.evaluateJavaScript("!!document.querySelector('.account') && !!document.querySelector('.agent-new-chat')") { value,_ in
                if value as? Bool == true { print("Desktop ready"); exit(0) }
                exit(1)
            }
        }
    }
}

MainActor.assumeIsolated {
    let app = NSApplication.shared
    let client = Client()
    app.setActivationPolicy(.regular)
    app.delegate = client
    withExtendedLifetime(client) { app.run() }
}
