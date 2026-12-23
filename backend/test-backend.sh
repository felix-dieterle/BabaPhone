#!/bin/bash
# BabaPhone Backend - Integration Test Script
# Usage: ./test-backend.sh [base-url]

BASE_URL="${1:-http://localhost:8080}"

echo "== Testing BabaPhone Backend at $BASE_URL =="
echo ""

HTTP_CODE=$(curl -s -o /dev/null -w "%{http_code}" "$BASE_URL")
if [ "$HTTP_CODE" -ne 200 ]; then
    echo "FAIL: Server not responding (HTTP $HTTP_CODE)"
    exit 1
fi
echo "OK: Server is running"
echo ""

echo "1) Register child device"
RESPONSE=$(curl -s -X POST "$BASE_URL/api/register.php" \
  -H "Content-Type: application/json" \
  -d '{"device_id":"test-child-device","device_type":"child","device_name":"Test Baby Phone"}')
echo "   $RESPONSE"
echo ""

echo "2) Register parent device"
RESPONSE=$(curl -s -X POST "$BASE_URL/api/register.php" \
  -H "Content-Type: application/json" \
  -d '{"device_id":"test-parent-device","device_type":"parent","device_name":"Test Parent Phone"}')
echo "   $RESPONSE"
echo ""

echo "3) Discover child devices"
RESPONSE=$(curl -s "$BASE_URL/api/discover.php?device_type=child")
echo "   $RESPONSE"
echo ""

echo "4) Send heartbeat"
RESPONSE=$(curl -s -X PUT "$BASE_URL/api/register.php" \
  -H "Content-Type: application/json" \
  -d '{"device_id":"test-child-device"}')
echo "   $RESPONSE"
echo ""

echo "5) Send connection signal"
RESPONSE=$(curl -s -X POST "$BASE_URL/api/signal.php" \
  -H "Content-Type: application/json" \
  -d '{"from_device_id":"test-parent-device","to_device_id":"test-child-device","signal_type":"connect"}')
echo "   $RESPONSE"
echo ""

echo "6) Retrieve signals for child device"
RESPONSE=$(curl -s "$BASE_URL/api/signal.php?device_id=test-child-device")
echo "   $RESPONSE"
echo ""

echo "7) Cleanup: unregister devices"
curl -s -X DELETE "$BASE_URL/api/register.php" \
  -H "Content-Type: application/json" \
  -d '{"device_id":"test-child-device"}' > /dev/null
curl -s -X DELETE "$BASE_URL/api/register.php" \
  -H "Content-Type: application/json" \
  -d '{"device_id":"test-parent-device"}' > /dev/null
echo "   OK"
echo ""

echo "All integration checks completed."
