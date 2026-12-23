<?php
/**
 * BabaPhone Backend Configuration
 *
 * Configuration for the BabaPhone signaling server.
 * All values can be overridden via environment variables.
 */

function babaphone_define($name, $value) {
    if (!defined($name)) {
        define($name, $value);
    }
}

// Database configuration (optional, storage is currently file-based)
babaphone_define('DB_HOST', getenv('DB_HOST') ?: 'localhost');
babaphone_define('DB_NAME', getenv('DB_NAME') ?: 'babaphone');
babaphone_define('DB_USER', getenv('DB_USER') ?: 'babaphone_user');
babaphone_define('DB_PASS', getenv('DB_PASS') ?: '');

// Server configuration
babaphone_define('SERVER_PORT', getenv('SERVER_PORT') ?: 8080);
babaphone_define('WEBSOCKET_PORT', getenv('WEBSOCKET_PORT') ?: 8081);

// Security
babaphone_define('REQUIRE_HTTPS', getenv('REQUIRE_HTTPS') ?: false);
babaphone_define('API_KEY_REQUIRED', getenv('API_KEY_REQUIRED') ?: false);
babaphone_define('API_KEY', getenv('API_KEY') ?: '');

// Session timeouts (in seconds)
babaphone_define('DEVICE_TIMEOUT', 300);   // 5 minutes
babaphone_define('CONNECTION_TIMEOUT', 600); // 10 minutes

// CORS settings
babaphone_define('ALLOWED_ORIGINS', getenv('ALLOWED_ORIGINS') ?: '*');

// Error reporting: only show errors when explicitly in debug mode
error_reporting(E_ALL);
ini_set('display_errors', getenv('BABAPHONE_DEBUG') ? '1' : '0');

// Timezone
date_default_timezone_set('Europe/Berlin');

// Enable CORS for API endpoints
$requestUri = $_SERVER['REQUEST_URI'] ?? '';
if (strpos($requestUri, '/api/') !== false) {
    header('Access-Control-Allow-Origin: ' . ALLOWED_ORIGINS);
    header('Access-Control-Allow-Methods: GET, POST, PUT, DELETE, OPTIONS');
    header('Access-Control-Allow-Headers: Content-Type, Authorization');
    header('Content-Type: application/json; charset=utf-8');
}

// Handle preflight requests
if (($_SERVER['REQUEST_METHOD'] ?? '') === 'OPTIONS') {
    http_response_code(200);
    exit();
}
