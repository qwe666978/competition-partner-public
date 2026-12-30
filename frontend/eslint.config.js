import js from '@eslint/js'
import tseslint from 'typescript-eslint'
import vue from 'eslint-plugin-vue'

export default tseslint.config(
  {
    ignores: ['dist/**', 'node_modules/**', '.cache/**', 'playwright-report/**', 'test-results/**'],
  },
  js.configs.recommended,
  ...tseslint.configs.recommended,
  ...vue.configs['flat/essential'],
  {
    files: ['**/*.vue'],
    languageOptions: {
      globals: {
        Event: 'readonly',
        HTMLInputElement: 'readonly',
        HTMLElement: 'readonly',
        HTMLDetailsElement: 'readonly',
        PointerEvent: 'readonly',
        KeyboardEvent: 'readonly',
        Node: 'readonly',
        document: 'readonly',
        File: 'readonly',
        crypto: 'readonly',
        AbortController: 'readonly',
      },
      parserOptions: { parser: tseslint.parser },
    },
  },
)
