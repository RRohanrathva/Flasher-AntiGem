package opencode

import "testing"

func TestShellOutlivesToolAndTurn(t *testing.T) {
	var m Manager
	emit := func(typ, data string) {
		m.attnEvent([]byte(`{"type":"`+typ+`","data":{"sessionID":"op-test",`+data+`}}`), map[string]string{}, nil)
	}
	emit("session.tool.called", `"name":"shell","id":"c","input":{"command":"sleep 30"}`)
	emit("session.tool.success", `"id":"c","metadata":{"shellID":"sh_7","status":"running"}`)
	emit("session.idle", `"id":"idle"`)
	if rows := m.commands.Snapshot("op-test"); len(rows) != 1 || rows[0].Task != "sh_7" || rows[0].Label != "sleep 30" {
		t.Fatal(rows)
	}
	emit("session.synthetic", `"metadata":{"source":"shell","shellID":"sh_7","state":"completed"}`)
	if rows := m.commands.Snapshot("op-test"); len(rows) != 0 {
		t.Fatal(rows)
	}
}
