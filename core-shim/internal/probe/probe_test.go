package probe

import (
	"context"
	"errors"
	"net"
	"testing"
	"time"

	"github.com/sagernet/sing-box/adapter"
	M "github.com/sagernet/sing/common/metadata"
)

type testBox struct {
	ctx context.Context
}

func (b *testBox) Context() context.Context          { return b.ctx }
func (b *testBox) Outbound() adapter.OutboundManager { return nil }

// blockingOutbound holds every dial until its context ends, which is what a stalled probe URL or
// tunnel handshake does to the HTTP client's dialer.
type blockingOutbound struct {
	started chan struct{}
}

func (b *blockingOutbound) Type() string           { return "blocking" }
func (b *blockingOutbound) Tag() string            { return "test" }
func (b *blockingOutbound) Network() []string      { return []string{"tcp"} }
func (b *blockingOutbound) Dependencies() []string { return nil }
func (b *blockingOutbound) ListenPacket(context.Context, M.Socksaddr) (net.PacketConn, error) {
	return nil, errors.New("listen not implemented")
}
func (b *blockingOutbound) DialContext(ctx context.Context, _ string, _ M.Socksaddr) (net.Conn, error) {
	if b.started != nil {
		select {
		case b.started <- struct{}{}:
		default:
		}
	}
	<-ctx.Done()
	return nil, ctx.Err()
}

func waitDial(t *testing.T, dial func(context.Context, string, string) (net.Conn, error), ctx context.Context, addr string) error {
	t.Helper()
	done := make(chan error, 1)
	go func() {
		_, err := dial(ctx, "tcp", addr)
		done <- err
	}()
	select {
	case err := <-done:
		return err
	case <-time.After(time.Second):
		t.Fatal("dial did not return after its context was cancelled")
		return nil
	}
}

func TestOutboundDialHonorsRequestContext(t *testing.T) {
	outbound := &blockingOutbound{}
	dial, cancelBatch := outboundDial(context.Background(), &testBox{ctx: context.Background()}, "test", outbound)
	defer cancelBatch()

	requestCtx, cancelRequest := context.WithTimeout(context.Background(), 20*time.Millisecond)
	defer cancelRequest()
	if err := waitDial(t, dial, requestCtx, "example.com:443"); !errors.Is(err, context.DeadlineExceeded) {
		t.Fatalf("dial error = %v, want context deadline exceeded", err)
	}
}

func TestOutboundDialHonorsBatchCancellation(t *testing.T) {
	outbound := &blockingOutbound{}
	dial, cancelBatch := outboundDial(context.Background(), &testBox{ctx: context.Background()}, "test", outbound)

	done := make(chan error, 1)
	go func() {
		_, err := dial(context.Background(), "tcp", "example.com:443")
		done <- err
	}()
	time.Sleep(10 * time.Millisecond)
	cancelBatch()
	select {
	case err := <-done:
		if !errors.Is(err, context.Canceled) {
			t.Fatalf("dial error = %v, want context canceled", err)
		}
	case <-time.After(time.Second):
		t.Fatal("dial did not return after batch cancellation")
	}
}

func TestTunnelResolvingDialHonorsRequestContext(t *testing.T) {
	outbound := &blockingOutbound{}
	dial := tunnelResolvingDial(context.Background(), outbound)

	requestCtx, cancelRequest := context.WithTimeout(context.Background(), 20*time.Millisecond)
	defer cancelRequest()
	if err := waitDial(t, dial, requestCtx, "1.1.1.1:443"); !errors.Is(err, context.DeadlineExceeded) {
		t.Fatalf("dial error = %v, want context deadline exceeded", err)
	}
}
