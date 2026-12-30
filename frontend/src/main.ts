import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import { loadFeatures } from './features/release/features'
import { router } from './router'
import 'element-plus/dist/index.css'
import './styles/main.css'
import './styles/matching-profile.css'
import './styles/security.css'
import './styles/competition-drafts.css'
import './styles/moderation.css'
import './styles/discovery.css'
import './styles/outbound-links.css'
import './styles/competition-leads.css'

void loadFeatures().finally(() => {
  createApp(App).use(createPinia()).use(router).mount('#app')
})
