package mobile

// RunRootHelper is the entry point of the app_process root helper. It is called from
// io.nekohasekai.sagernet.root.RootHelper after loading libthrone.so as uid 0.
//
// Modes:
//   - "auto_redirect": arg is the Unix socket path shared with the app process.
//   - "ebpf":          arg is the path of the minimal sing-box JSON config file.
func RunRootHelper(mode string, arg string) error {
	return runRootHelper(mode, arg)
}
