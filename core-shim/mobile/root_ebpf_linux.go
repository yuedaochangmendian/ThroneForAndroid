//go:build with_ebpf && (linux || android)

package mobile

import (
	"fmt"
	"io"
	"os"
	"path/filepath"

	E "github.com/sagernet/sing/common/exceptions"
)

// configureRootHelperDirectories prepares the helper's writable working/temp directories and sets the
// package-level sBasePath/sWorkingPath/sTempPath globals read by newBoxContext and box.New (the cache
// file is created under working). The app's private files directory is preferred so helper state stays
// private to this install; /data/local/tmp/throne-root-helper is the fallback for SELinux denials.
func configureRootHelperDirectories(configPath string) error {
	var candidates []string
	if configPath != "" {
		// configPath is <app filesDir>/root/ebpf.json.
		filesDir := filepath.Dir(filepath.Dir(configPath))
		if filesDir != "." && filesDir != "/" {
			candidates = append(candidates, filepath.Join(filesDir, "root", "helper"))
		}
	}
	candidates = append(candidates, "/data/local/tmp/throne-root-helper")
	var lastErr error
	for _, base := range candidates {
		working := filepath.Join(base, "working")
		temp := filepath.Join(base, "temp")
		if err := ensureDirectory(working, 0o700); err != nil {
			lastErr = err
			continue
		}
		if err := ensureDirectory(temp, 0o700); err != nil {
			lastErr = err
			continue
		}
		probe := filepath.Join(working, ".write-test")
		if err := os.WriteFile(probe, []byte("ok"), 0o600); err != nil {
			lastErr = err
			continue
		}
		_ = os.Remove(probe)
		sBasePath = base
		sWorkingPath = working
		sTempPath = temp
		return nil
	}
	if lastErr == nil {
		lastErr = E.New("no writable location")
	}
	return E.Cause(lastErr, "root helper has no writable working directory (tried app files and /data/local/tmp/throne-root-helper)")
}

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
	if err := configureRootHelperDirectories(configPath); err != nil {
		return err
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
