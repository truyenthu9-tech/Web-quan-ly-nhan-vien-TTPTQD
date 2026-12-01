import {defineConfig} from 'vite';
export default defineConfig({server:{host:'127.0.0.1',port:5173,strictPort:true,proxy:{'/api/v1':process.env.GATEWAY_URL || 'http://127.0.0.1:8080'}}});
