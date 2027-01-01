#include "nearby_presence.hpp"
#include <cassert>
#include <iostream>
int main(){obsnearby::Presence p;std::string i="id",a="1:2",b="1:3";assert(p.due(i,a,0));assert(!p.online(i,a,0));p.success(i,a,1);assert(p.online(i,a,15001));assert(!p.online(i,a,15002));assert(!p.due(i,a,200));assert(p.due(i,b,200));p.success(i,a,201);assert(!p.online(i,b,201));p.success(i,b,202);assert(p.online(i,b,203));p.failure(i,b,204);assert(!p.online(i,b,204));assert(!p.due(i,b,1203));assert(p.due(i,b,1204));p.reset();assert(!p.online(i,b,1204));assert(p.due(i,b,1204));p.retain({});assert(!p.online(i,b,1205));std::cout<<"Presence authenticated freshness, restart and backoff passed\n";}
