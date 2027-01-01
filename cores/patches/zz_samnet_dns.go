package main

// Added by the Sam net build: Android has no /etc/resolv.conf, so a pure-Go
// binary started from an app would try 127.0.0.1:53. Use the resolvers the app
// passes in SAMNET_DNS (comma separated host:port), or public ones.

import (
	"context"
	"net"
	"os"
	"strings"
	"time"
)

func init() {
	env := os.Getenv("SAMNET_DNS")
	if env == "" {
		if _, err := os.Stat("/etc/resolv.conf"); err == nil {
			return
		}
		env = "1.1.1.1:53,8.8.8.8:53,9.9.9.9:53"
	}
	servers := strings.Split(env, ",")
	net.DefaultResolver = &net.Resolver{
		PreferGo: true,
		Dial: func(ctx context.Context, network, address string) (net.Conn, error) {
			d := net.Dialer{Timeout: 4 * time.Second}
			var last error
			for _, s := range servers {
				s = strings.TrimSpace(s)
				if s == "" {
					continue
				}
				if !strings.Contains(s, ":") {
					s += ":53"
				}
				c, err := d.DialContext(ctx, "udp", s)
				if err == nil {
					return c, nil
				}
				last = err
			}
			return nil, last
		},
	}
}
