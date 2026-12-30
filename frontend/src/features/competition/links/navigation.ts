// Called only after the confirmation component has revalidated a stored, approved link.
// This page may itself have been opened by another window. Clear that association before leaving.
// index.html separately sets no-referrer for the outgoing request.
type OutboundWindow = Pick<Window, 'opener'> & { location: Pick<Location, 'assign'> }
export const outboundNavigation = {
  open(url: string, browser: OutboundWindow = window): void {
    try {
      browser.opener = null
      if (browser.opener !== null) throw new Error('Opener association remains')
    } catch {
      throw new Error('无法解除来源窗口关联，已停止离站。请在新窗口直接打开本站后重试。')
    }
    browser.location.assign(url)
  },
}
