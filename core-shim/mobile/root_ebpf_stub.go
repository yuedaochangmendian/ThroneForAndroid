//go:build !with_ebpf || (!linux && !android)

package mobile

import E "github.com/sagernet/sing/common/exceptions"

func runEbpfHelper(configPath string) error {
	return E.New("eBPF inbound is not included in this build")
}
