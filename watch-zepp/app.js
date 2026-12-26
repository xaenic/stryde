import { BaseApp } from '@zeppos/zml/base-app'

// BaseApp sets up messaging with the Side Service; pages talk to it through this.request.
App(
  BaseApp({
    globalData: {},
    onCreate() {},
    onDestroy() {},
  }),
)
