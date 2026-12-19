//go:build !linux && !android

package mobile

import (
	"os"

	"github.com/sagernet/sing-box/adapter"
	"github.com/sagernet/sing/common/control"
)

func createPlatformAutoRedirect(options adapter.AutoRedirectOptions, onHelperExit func(string)) (adapter.AutoRedirectSession, error) {
	return nil, os.ErrInvalid
}

func runAutoRedirectHelper(socketPath string) error {
	return os.ErrInvalid
}

func runAutoRedirectCleanup(path string) error {
	return os.ErrInvalid
}

func platformAutoRedirectSupported() bool { return false }

var _ = control.NewDefaultInterfaceFinder
