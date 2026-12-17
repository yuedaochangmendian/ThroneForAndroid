//go:build !linux && !android

package mobile

import E "github.com/sagernet/sing/common/exceptions"

func runRootHelper(mode, arg string) error {
	return E.New("root helper is only supported on Android/Linux")
}
