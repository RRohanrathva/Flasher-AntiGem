package opencode

import "strings"

// Called on the bridge's existing global event stream, including while no chat is open.
func (m *Manager) commandEvent(chat, typ string, d map[string]interface{}) {
	call := str(d, "id")
	switch typ {
	case "session.tool.called":
		switch strings.ToLower(str(d, "name")) {
		case "shell", "bash", "pty", "terminal":
			input, _ := d["input"].(map[string]interface{})
			m.commands.Start(chat, call, str(input, "command", "cmd"))
		}
	case "permission.asked":
		src, _ := d["source"].(map[string]interface{})
		m.commands.Wait(chat, str(src, "id"), call)
	case "permission.replied":
		m.commands.Reply(chat, str(d, "requestID", "id"), str(d, "reply") != "reject")
	case "session.execution.succeeded", "session.execution.failed", "session.execution.interrupted", "session.idle":
		m.commands.EndTurn(chat)
	}
}

func (m *Manager) commandResult(chat, typ, call, source, shell, status string) {
	if typ == "session.synthetic" {
		if source == "shell" {
			m.commands.Finish(chat, "", shell)
		}
		return
	}
	if typ == "session.tool.success" && shell != "" && status == "running" {
		// The watcher can connect after the tool was called.
		m.commands.Start(chat, call, shell)
		m.commands.Detach(chat, call, shell)
	} else {
		m.commands.Result(chat, call)
	}
}
