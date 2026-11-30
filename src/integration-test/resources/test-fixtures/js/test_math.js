// PJBClient integration test - JavaScript math test fixture
// Tests basic arithmetic and JSON handling in the V8 sandbox.

(function() {
    'use strict';

    function add(a, b) {
        return a + b;
    }

    function multiply(a, b) {
        return a * b;
    }

    function createObject() {
        return {
            name: 'test',
            values: [1, 2, 3],
            nested: { deep: true }
        };
    }

    var result = {
        status: 'ok',
        add: add(2, 3),
        multiply: multiply(4, 5),
        object: createObject(),
        json: JSON.stringify({ hello: 'world' })
    };

    if (typeof exports !== 'undefined') {
        exports.result = result;
    }

    return result;
})();
