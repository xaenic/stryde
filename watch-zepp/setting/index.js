// The Settings App: Zepp app → Device → Stryde. It stores the pairing code that Stryde shows in
// Settings → Watches; the Side Service reads it from settings storage.

const MESSAGES = {
  not_paired: 'Enter the pairing code from Stryde → Settings → Watches.',
  bad_code: 'Stryde rejected this code. Check Stryde → Settings → Watches.',
  unreachable: 'Couldn’t reach Stryde. Open Stryde, turn on the Zepp watch bridge in Settings → Watches, then test again.',
  bad_response: 'Stryde answered, but not as expected. Update Stryde and try again.',
}

function readStatus(storage) {
  try {
    const s = JSON.parse(storage.getItem('status') || 'null')
    if (!s || !s.at) return 'Not tested yet.'
    const time = new Date(s.at).toLocaleTimeString()
    return s.ok ? `Connected to Stryde (${time}).` : `${MESSAGES[s.error] || 'Sync failed.'} (${time})`
  } catch (e) {
    return 'Not tested yet.'
  }
}

AppSettingsPage({
  build({ settingsStorage }) {
    return Section({}, [
      View({ style: { padding: '12px 16px' } }, [
        Text({ bold: true, paragraph: true }, ['Stryde']),
        Text({ paragraph: true }, [
          'Workouts you record on the watch sync to the Stryde Android app on this phone. Open Stryde, go to Settings → Watches, turn on the Zepp watch bridge and enter the code it shows here.',
        ]),
      ]),
      TextInput({
        label: 'Pairing code',
        placeholder: 'e.g. K7Q2 MX4P',
        settingsKey: 'pairingCode',
      }),
      View({ style: { padding: '12px 16px' } }, [
        Button({
          label: 'Test connection',
          color: 'primary',
          onClick: () => settingsStorage.setItem('testAt', String(Date.now())),
        }),
      ]),
      View({ style: { padding: '0 16px 16px' } }, [Text({ paragraph: true }, [readStatus(settingsStorage)])]),
    ])
  },
})
