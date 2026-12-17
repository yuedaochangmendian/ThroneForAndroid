// Package mobile is the gomobile-bound surface of ThroneCore for Android. It owns the sing-box
// instance (the fork's root box.New over a context this package builds), mirroring internal/rpc
// and internal/boxmain without their IPC, signal and desktop-only wiring; none of those packages
// may be imported here.
package mobile

import (
	"os"
	"runtime"

	C "github.com/sagernet/sing-box/constant"
	E "github.com/sagernet/sing/common/exceptions"

	// Pins the gomobile bind runtime in go.mod the same way the sing-box fork does.
	_ "github.com/sagernet/gomobile"
)

type SetupOptions struct {
	BasePath         string
	WorkingPath      string
	TempPath         string
	ApkPath          string
	NativeLibraryDir string
	LogMaxLines      int32
	Debug            bool
}

var (
	sBasePath         string
	sWorkingPath      string
	sTempPath         string
	sApkPath          string
	sNativeLibraryDir string
	sDebug            bool
)

func ensureDirectory(path string, mode os.FileMode) error {
	if path == "" {
		return nil
	}
	if err := os.MkdirAll(path, mode); err != nil {
		return E.Cause(err, "create ", path)
	}
	return nil
}

func Setup(options *SetupOptions) error {
	if options == nil {
		return E.New("nil setup options")
	}
	sBasePath = options.BasePath
	sWorkingPath = options.WorkingPath
	sTempPath = options.TempPath
	sApkPath = options.ApkPath
	sNativeLibraryDir = options.NativeLibraryDir
	sDebug = options.Debug
	pump.setLimit(int(options.LogMaxLines))
	for _, dir := range []string{sBasePath, sWorkingPath, sTempPath} {
		if err := ensureDirectory(dir, 0o755); err != nil {
			return err
		}
	}
	return nil
}

func Version() string {
	return C.Version
}

func GoVersion() string {
	return runtime.Version() + ", " + runtime.GOOS + "/" + runtime.GOARCH
}
