// A form field's writer keeps the view's state of the field: what the host
// writes back is compared with what was typed.
import 'package:flutter_test/flutter_test.dart';
import 'package:remote_bridge_flutter/remote_bridge_flutter.dart';

import 'support/fake_channel.dart';

void main() {
  test('a value written back that equals the state before the typing is a change', () {
    final coordinator = ScopeCoordinator(
      CoordinatorConfig(
        appId: 'field.session',
        baseWebSocketUrl: 'ws://field.invalid',
        persistentStorage: InMemoryClientStorage(),
        connectChannel: (uri, protocols) => FakeChannel(),
      ),
    );
    const vsid = 'aaaaaaaaaaaa:1';
    final view = ViewBinding(vsid);
    coordinator.viewMap[vsid] = view;
    var draws = 0;
    view.forceUpdate = () => draws++;

    view.setValues({'#': vsid, 'cep': '12345678'});
    coordinator.setField(vsid, 'cep', '12345-6780');
    expect(view.values['cep'], '12345-6780');
    expect(draws, 2);
    expect(coordinator.formMap[vsid], {'cep': '12345-6780'});

    view.mergeValues({'#': vsid, '~': true, 'cep': '12345678'});
    expect(view.values['cep'], '12345678');

    coordinator.setField(vsid, 'cep', null);
    expect(view.values.containsKey('cep'), isFalse);
  });
}
