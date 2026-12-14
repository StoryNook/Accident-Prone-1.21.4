FROM node:20
WORKDIR /bot
COPY package.json package-lock.json ./
RUN npm ci --ignore-scripts --no-audit --no-fund
COPY bot.js ./
USER node
CMD ["node", "bot.js"]
