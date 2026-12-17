//go:build linux || android

package mobile

import E "github.com/sagernet/sing/common/exceptions"

func runRootHelper(mode, arg string) error {
	switch mode {
	case "auto_redirect":
		return runAutoRedirectHelper(arg)
	case "ebpf":
		return runEbpfHelper(arg)
	default:
		return E.New("unknown root helper mode: ", mode)
	}
}
