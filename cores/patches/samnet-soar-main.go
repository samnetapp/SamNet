// samnet-soar: a small SOCKS5 front for the Soar DNS tunnel client library.
// Written for Sam net; only uses the public soar.Client API.
package main

import (
	"context"
	"crypto/ed25519"
	"encoding/base64"
	"encoding/binary"
	"flag"
	"fmt"
	"io"
	"net"
	"os"
	"strconv"
	"strings"
	"time"

	"github.com/getlantern/soar"
)

func main() {
	zone := flag.String("zone", "", "tunnel zone")
	pub := flag.String("pubkey", "", "server public key, base64")
	res := flag.String("resolvers", "8.8.8.8:53,1.1.1.1:53", "comma separated resolvers")
	listen := flag.String("listen", "127.0.0.1:1080", "SOCKS5 listen address")
	flag.Parse()
	k, err := base64.StdEncoding.DecodeString(strings.TrimSpace(*pub))
	if err != nil || len(k) != ed25519.PublicKeySize {
		fmt.Fprintln(os.Stderr, "bad -pubkey")
		os.Exit(2)
	}
	var rs []string
	for _, r := range strings.Split(*res, ",") {
		if r = strings.TrimSpace(r); r != "" {
			if !strings.Contains(r, ":") {
				r += ":53"
			}
			rs = append(rs, r)
		}
	}
	c, err := soar.NewClient(soar.Config{Zone: *zone, ServerKey: ed25519.PublicKey(k), Resolvers: rs})
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
	ln, err := net.Listen("tcp", *listen)
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
	fmt.Println("listening", ln.Addr())
	for {
		conn, err := ln.Accept()
		if err != nil {
			continue
		}
		go handle(c, conn)
	}
}

func handle(c *soar.Client, conn net.Conn) {
	defer conn.Close()
	conn.SetDeadline(time.Now().Add(30 * time.Second))
	b := make([]byte, 262)
	if _, err := io.ReadFull(conn, b[:2]); err != nil || b[0] != 5 {
		return
	}
	if _, err := io.ReadFull(conn, b[:int(b[1])]); err != nil {
		return
	}
	conn.Write([]byte{5, 0})
	if _, err := io.ReadFull(conn, b[:4]); err != nil || b[1] != 1 {
		conn.Write([]byte{5, 7, 0, 1, 0, 0, 0, 0, 0, 0})
		return
	}
	var host string
	switch b[3] {
	case 1:
		io.ReadFull(conn, b[:4])
		host = net.IP(b[:4]).String()
	case 4:
		io.ReadFull(conn, b[:16])
		host = net.IP(b[:16]).String()
	case 3:
		io.ReadFull(conn, b[:1])
		n := int(b[0])
		io.ReadFull(conn, b[:n])
		host = string(b[:n])
	default:
		return
	}
	io.ReadFull(conn, b[:2])
	port := binary.BigEndian.Uint16(b[:2])
	ctx, cancel := context.WithTimeout(context.Background(), 25*time.Second)
	up, err := c.DialContext(ctx, "tcp", net.JoinHostPort(host, strconv.Itoa(int(port))))
	cancel()
	if err != nil {
		conn.Write([]byte{5, 5, 0, 1, 0, 0, 0, 0, 0, 0})
		return
	}
	defer up.Close()
	conn.Write([]byte{5, 0, 0, 1, 0, 0, 0, 0, 0, 0})
	conn.SetDeadline(time.Time{})
	go func() { io.Copy(up, conn); up.Close() }()
	io.Copy(conn, up)
}
