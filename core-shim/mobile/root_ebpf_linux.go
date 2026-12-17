//go:build with_ebpf && (linux || android)

package mobile

import (
	"fmt"
	"io"
	"os"

	E "github.com/sagernet/sing/common/exceptions"
)

// runEbpfHelper starts the minimal root-side eBPF sing-box instance from a JSON config file,
// prints a readiness marker for the app process, then runs until stdin is closed (the app
// process holds the stdin pipe open for the lifetime of the service).
func runEbpfHelper(configPath string) error {
	content, err := os.ReadFile(configPath)
	// The config may contain the mixed inbound credentials; remove the temporary copy immediately.
	_ = os.Remove(configPath)
	if err != nil {
		return E.Cause(err, "read root eBPF config")
	}
	instance, err := NewInstance(&rootHelperPlatform{}, &StartOptions{CoreConfig: string(content)})
	if err != nil {
		return E.Cause(err, "create root eBPF instance")
	}
	if err := instance.Start(); err != nil {
		_ = instance.Close()
		return E.Cause(err, "start root eBPF instance")
	}
	fmt.Fprintln(os.Stdout, "THRONE_ROOT_HELPER_READY")
	_, _ = io.Copy(io.Discard, os.Stdin)
	return instance.Close()
}
