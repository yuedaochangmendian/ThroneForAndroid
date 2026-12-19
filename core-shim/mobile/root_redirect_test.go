//go:build linux || android

package mobile

import (
	"errors"
	"strings"
	"testing"
)

func TestRootHelperExitError(t *testing.T) {
	// A helper that exits cleanly before connecting reaches this path; E.Cause(nil) would panic with
	// "cause on an nil error" and abort the whole core process.
	err := rootHelperExitError(nil, "")
	if err == nil || !strings.Contains(err.Error(), "exit status 0") {
		t.Fatalf("nil cause: got %v", err)
	}

	err = rootHelperExitError(nil, "helper said no")
	if err == nil || !strings.Contains(err.Error(), "helper said no") {
		t.Fatalf("output without wait error: got %v", err)
	}

	exitErr := errors.New("exit status 1")
	err = rootHelperExitError(exitErr, "")
	if err == nil || !errors.Is(err, exitErr) || !strings.Contains(err.Error(), "root permission denied") {
		t.Fatalf("wait error: got %v", err)
	}

	err = rootHelperExitError(exitErr, "boom")
	if err == nil || !strings.Contains(err.Error(), "boom") {
		t.Fatalf("output with wait error: got %v", err)
	}
}
