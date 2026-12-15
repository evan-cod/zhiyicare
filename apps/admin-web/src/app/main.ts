import { createApp } from 'vue'
import { createPinia } from 'pinia'
import '@fontsource-variable/figtree'
import '@/ui/styles/foundation.css'
import '@/ui/styles/interactions.css'
import App from './App.vue'
import router from '@/router'

const app = createApp(App)
app.use(createPinia())
app.use(router)
app.mount('#app')
