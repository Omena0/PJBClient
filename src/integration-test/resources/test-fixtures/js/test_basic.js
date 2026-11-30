// PJBClient integration test - JavaScript test fixture
// This script is registered on the client via client_mod.session().register_script()
// and executed in the V8 sandbox.

(function() {
    'use strict';

    var result = {
        status: 'ok',
        test: 'javascript_integration',
        value: 42,
        message: 'Hello from PJBClient JS sandbox'
    };

    // Expose result for the test harness to read
    if (typeof exports !== 'undefined') {
        exports.result = result;
    }

    return result;
})();
